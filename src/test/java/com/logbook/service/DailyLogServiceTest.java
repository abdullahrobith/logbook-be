package com.logbook.service;

import com.logbook.entity.DailyLog;
import com.logbook.entity.LogTask;
import com.logbook.project.ProjectRepository;
import com.logbook.repository.DailyLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class DailyLogServiceTest {

    private static final ZoneId JAKARTA = ZoneId.of("Asia/Jakarta");
    private static final Instant NOW = Instant.parse("2026-11-11T03:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 11);

    private DailyLogRepository dailyLogRepository;
    private DeadlineService deadlineService;
    private ProjectRepository projectRepository;
    private DailyLogService service;

    @BeforeEach
    void setUp() {
        dailyLogRepository = mock(DailyLogRepository.class);
        projectRepository = mock(ProjectRepository.class);
        when(projectRepository.findAllProjectInfoByIds(any())).thenReturn(List.of());
        deadlineService = new DeadlineService(
                true,
                JAKARTA,
                Clock.fixed(NOW, JAKARTA)
        );
        service = new DailyLogService(
                dailyLogRepository,
                deadlineService,
                mock(CalendarService.class),
                mock(DayDtoMapper.class),
                projectRepository,
                Clock.fixed(NOW, JAKARTA),
                mock(NotificationService.class)
        );
    }

    @Test
    void createDailyLogShouldInsertDraftWithDefaultScheduleWhenMissing() {
        LocalDate date = TODAY;
        DailyLog created = draftLog(13L, date, List.of());

        when(dailyLogRepository.findByUserIdAndLogDate(1L, date))
                .thenReturn(Optional.empty(), Optional.of(created));
        when(dailyLogRepository.insertDraftIfAbsent(
                eq(1L),
                eq(date),
                eq((short) 1),
                eq("DRAF"),
                any()
        )).thenReturn(1);

        var response = service.createDailyLog(1L, date);

        assertEquals(13L, response.id());
        assertEquals("DRAF", response.status());
        verify(dailyLogRepository).insertDraftIfAbsent(
                eq(1L),
                eq(date),
                eq((short) 1),
                eq("DRAF"),
                any()
        );
    }

    @Test
    void createDailyLogShouldReturnExistingLogWithoutSavingDuplicate() {
        LocalDate date = TODAY;
        DailyLog existing = mock(DailyLog.class);
        when(existing.getId()).thenReturn(12L);
        when(existing.getUserId()).thenReturn(1L);
        when(existing.getLogDate()).thenReturn(date);
        when(existing.getStatus()).thenReturn("DRAF");
        when(existing.getTasks()).thenReturn(java.util.List.of());
        when(dailyLogRepository.findByUserIdAndLogDate(1L, date))
                .thenReturn(Optional.of(existing));

        var response = service.createDailyLog(1L, date);

        assertEquals(12L, response.id());
        verify(dailyLogRepository, never()).save(any(DailyLog.class));
    }

    @Test
    void submitDailyLogShouldMarkSubmittedWhenDraftHasTasks() {
        LocalDate date = TODAY;
        LogTask task = mock(LogTask.class);
        when(task.getProjectId()).thenReturn(1L);
        when(task.getStartMinute()).thenReturn(540); // 09:00
        when(task.getDurationMinutes()).thenReturn((short) 30);

        DailyLog dailyLog = draftLog(10L, date, List.of(task));
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(dailyLog));
        when(dailyLogRepository.save(dailyLog)).thenReturn(dailyLog);

        var response = service.submitDailyLog(1L, 10L);

        assertNotNull(response);
        verify(dailyLog).submit(any());
        verify(dailyLogRepository).save(dailyLog);
    }

    @Test
    void submitDailyLogShouldBeIdempotentWhenAlreadySubmitted() {
        LocalDate date = TODAY;
        DailyLog dailyLog = draftLog(10L, date, List.of());
        when(dailyLog.getStatus()).thenReturn("MENUNGGU");
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(dailyLog));

        var response = service.submitDailyLog(1L, 10L);

        assertEquals(10L, response.id());
        verify(dailyLog, never()).submit(any());
        verify(dailyLogRepository, never()).save(any(DailyLog.class));
    }

    @Test
    void submitDailyLogShouldFailWhenDraftHasNoTasks() {
        LocalDate date = TODAY;
        DailyLog dailyLog = draftLog(10L, date, List.of());
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(dailyLog));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.submitDailyLog(1L, 10L)
        );

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        verify(dailyLog, never()).submit(any());
    }

    @Test
    void createDailyLogShouldFailAfterDeadlineWhenMissing() {
        LocalDate date = TODAY.minusDays(1);

        when(dailyLogRepository.findByUserIdAndLogDate(1L, date))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.createDailyLog(1L, date)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertTrue(exception.getReason().contains("Batas hari"));
        verify(dailyLogRepository, never()).insertDraftIfAbsent(
                any(), any(), any(), any(), any());
    }

    @Test
    void submitDailyLogShouldFailAfterDeadline() {
        LocalDate date = TODAY.minusDays(1);
        LogTask task = mock(LogTask.class);
        when(task.getProjectId()).thenReturn(1L);
        when(task.getStartMinute()).thenReturn(540); // 09:00
        when(task.getDurationMinutes()).thenReturn((short) 30);

        DailyLog dailyLog = draftLog(10L, date, List.of(task));
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(dailyLog));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.submitDailyLog(1L, 10L)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertTrue(exception.getReason().contains("Batas hari"));
        verify(dailyLog, never()).submit(any());
        verify(dailyLogRepository, never()).save(any(DailyLog.class));
    }

    @Test
    void withdrawDailyLogShouldFailAfterDeadline() {
        LocalDate date = TODAY.minusDays(1);
        DailyLog dailyLog = draftLog(10L, date, List.of());
        when(dailyLog.getStatus()).thenReturn("MENUNGGU");
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(dailyLog));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.withdrawDailyLog(1L, 10L)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertTrue(exception.getReason().contains("Batas hari"));
        verify(dailyLog, never()).withdraw(any());
        verify(dailyLogRepository, never()).save(any(DailyLog.class));
    }

    @Test
    void createDailyLogShouldFailForFutureDateWhenMissing() {
        LocalDate date = TODAY.plusDays(1);

        when(dailyLogRepository.findByUserIdAndLogDate(1L, date))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.createDailyLog(1L, date)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertTrue(exception.getReason().contains("belum tiba"));
        verify(dailyLogRepository, never()).insertDraftIfAbsent(
                any(), any(), any(), any(), any());
    }

    @Test
    void submitDailyLogShouldFailForFutureDate() {
        LocalDate date = TODAY.plusDays(1);
        LogTask task = mock(LogTask.class);
        when(task.getProjectId()).thenReturn(1L);
        when(task.getStartMinute()).thenReturn(540); // 09:00
        when(task.getDurationMinutes()).thenReturn((short) 30);

        DailyLog dailyLog = draftLog(10L, date, List.of(task));
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(dailyLog));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.submitDailyLog(1L, 10L)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertTrue(exception.getReason().contains("belum tiba"));
        verify(dailyLog, never()).submit(any());
        verify(dailyLogRepository, never()).save(any(DailyLog.class));
    }

    @Test
    void withdrawDailyLogShouldFailForFutureDate() {
        LocalDate date = TODAY.plusDays(1);
        DailyLog dailyLog = draftLog(10L, date, List.of());
        when(dailyLog.getStatus()).thenReturn("MENUNGGU");
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(dailyLog));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.withdrawDailyLog(1L, 10L)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        assertTrue(exception.getReason().contains("belum tiba"));
        verify(dailyLog, never()).withdraw(any());
        verify(dailyLogRepository, never()).save(any(DailyLog.class));
    }

    @Test
    void submitDailyLogShouldFailWhenDailyLogIsNotFound() {
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.submitDailyLog(1L, 10L)
        );

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    void withdrawDailyLogShouldMarkDraftWhenSubmitted() {
        LocalDate date = TODAY;
        DailyLog dailyLog = draftLog(10L, date, List.of());
        when(dailyLog.getStatus()).thenReturn("MENUNGGU");
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(dailyLog));
        when(dailyLogRepository.save(dailyLog)).thenReturn(dailyLog);

        var response = service.withdrawDailyLog(1L, 10L);

        assertEquals(10L, response.id());
        verify(dailyLog).withdraw(any());
        verify(dailyLogRepository).save(dailyLog);
    }

    @Test
    void withdrawDailyLogShouldBeIdempotentWhenAlreadyDraft() {
        LocalDate date = TODAY;
        DailyLog dailyLog = draftLog(10L, date, List.of());
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(dailyLog));

        var response = service.withdrawDailyLog(1L, 10L);

        assertEquals("DRAF", response.status());
        verify(dailyLog, never()).withdraw(any());
        verify(dailyLogRepository, never()).save(any(DailyLog.class));
    }

    @Test
    void withdrawDailyLogShouldFailWhenStatusCannotBeWithdrawn() {
        LocalDate date = TODAY;
        DailyLog dailyLog = draftLog(10L, date, List.of());
        when(dailyLog.getStatus()).thenReturn("DITOLAK");
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.of(dailyLog));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.withdrawDailyLog(1L, 10L)
        );

        assertEquals(HttpStatus.CONFLICT, exception.getStatusCode());
        verify(dailyLog, never()).withdraw(any());
    }

    @Test
    void withdrawDailyLogShouldFailWhenDailyLogIsNotFound() {
        when(dailyLogRepository.findByIdAndUserId(10L, 1L))
                .thenReturn(Optional.empty());

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.withdrawDailyLog(1L, 10L)
        );

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
    }

    @Test
    void getDailyLogShouldReportMissedDayEditableWhenDeadlineRuleIsInactive() {
        LocalDate yesterday = TODAY.minusDays(1);
        DailyLog missed = missedLog(yesterday);
        when(dailyLogRepository.findByUserIdAndLogDate(1L, yesterday))
                .thenReturn(Optional.of(missed));

        DailyLogService relaxed = new DailyLogService(
                dailyLogRepository,
                new DeadlineService(false, JAKARTA, Clock.fixed(NOW, JAKARTA)),
                mock(CalendarService.class),
                mock(DayDtoMapper.class),
                projectRepository,
                Clock.fixed(NOW, JAKARTA),
                mock(NotificationService.class)
        );

        var response = relaxed.getDailyLog(1L, yesterday);

        assertEquals("TERLEWAT", response.status());
        assertTrue(response.editable());
        verify(dailyLogRepository, never()).save(any(DailyLog.class));
    }

    @Test
    void createDailyLogShouldReopenMissedDayWhenDeadlineRuleIsInactive() {
        LocalDate yesterday = TODAY.minusDays(1);
        DailyLog missed = missedLog(yesterday);
        when(dailyLogRepository.findByUserIdAndLogDate(1L, yesterday))
                .thenReturn(Optional.of(missed));
        when(dailyLogRepository.save(missed)).thenReturn(missed);

        DailyLogService relaxed = new DailyLogService(
                dailyLogRepository,
                new DeadlineService(false, JAKARTA, Clock.fixed(NOW, JAKARTA)),
                mock(CalendarService.class),
                mock(DayDtoMapper.class),
                projectRepository,
                Clock.fixed(NOW, JAKARTA),
                mock(NotificationService.class)
        );

        var response = relaxed.createDailyLog(1L, yesterday);

        assertEquals("DRAF", response.status());
        assertTrue(response.editable());
        assertEquals("DRAF", missed.getStatus());
        verify(dailyLogRepository).save(missed);
    }

    @Test
    void getDailyLogShouldKeepMissedDayLockedWhenDeadlineRuleIsActive() {
        LocalDate yesterday = TODAY.minusDays(1);
        DailyLog missed = draftLog(15L, yesterday, List.of());
        when(missed.getStatus()).thenReturn("TERLEWAT");
        when(dailyLogRepository.findByUserIdAndLogDate(1L, yesterday))
                .thenReturn(Optional.of(missed));

        var response = service.getDailyLog(1L, yesterday);

        assertEquals("TERLEWAT", response.status());
        assertFalse(response.editable());
        verify(missed, never()).reopenAsDraft(any());
        verify(dailyLogRepository, never()).save(any(DailyLog.class));
    }

    private DailyLog missedLog(LocalDate date) {
        return new DailyLog(
                15L,
                date,
                (short) 1,
                "TERLEWAT",
                NOW.atOffset(ZoneOffset.ofHours(7)),
                NOW.atOffset(ZoneOffset.ofHours(7))
        );
    }

    private DailyLog draftLog(Long id, LocalDate date, List<LogTask> tasks) {
        DailyLog dailyLog = mock(DailyLog.class);
        when(dailyLog.getId()).thenReturn(id);
        when(dailyLog.getUserId()).thenReturn(1L);
        when(dailyLog.getLogDate()).thenReturn(date);
        when(dailyLog.getStatus()).thenReturn("DRAF");
        when(dailyLog.getTasks()).thenReturn(tasks);
        return dailyLog;
    }
}
