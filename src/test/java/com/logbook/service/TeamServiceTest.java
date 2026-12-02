package com.logbook.service;

import com.logbook.dto.PendingDayResponse;
import com.logbook.dto.PendingDayStatus;
import com.logbook.dto.TeamMemberResponse;
import com.logbook.dto.TeamScope;
import com.logbook.entity.DailyLog;
import com.logbook.entity.LogTask;
import com.logbook.entity.User;
import com.logbook.repository.DailyLogRepository;
import com.logbook.repository.PendingDayCountProjection;
import com.logbook.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TeamServiceTest {

    private static final ZoneId JAKARTA = ZoneId.of("Asia/Jakarta");
    private static final Instant NOW = Instant.parse("2026-11-11T03:00:00Z");

    private UserRepository userRepository;
    private DailyLogRepository dailyLogRepository;
    private Clock clock;
    private TeamService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        dailyLogRepository = mock(DailyLogRepository.class);
        clock = Clock.fixed(NOW, JAKARTA);
        service = new TeamService(userRepository, dailyLogRepository, clock);
    }

    @Test
    void supervisorGetsOnlyOwnTeam() {
        User supervisor = user(10L, "atasan@contoh.id", "Atasan", false);
        User member = user(1L, "rina@contoh.id", "Rina", false);

        when(userRepository.findByEmailAtasanIgnoreCaseAndActiveTrueOrderByFullNameAsc(
                "atasan@contoh.id"
        )).thenReturn(List.of(member));
        when(dailyLogRepository.findByUserIdInAndLogDate(List.of(1L), LocalDate.now(clock)))
                .thenReturn(List.of());
        when(dailyLogRepository.countByUserIdInAndStatus(List.of(1L), "MENUNGGU"))
                .thenReturn(List.of());

        List<TeamMemberResponse> result = service.getTeam(supervisor, TeamScope.ATASAN);

        assertEquals(1, result.size());
        assertEquals(1L, result.get(0).userId());
        assertEquals("BELUM_MULAI", result.get(0).status());
        assertEquals(0, result.get(0).totalDurationMinutes());
        assertEquals(0L, result.get(0).pendingDays());
        verify(userRepository, never()).findByActiveTrueOrderByFullNameAsc();
    }

    @Test
    void adminGetsAllActiveUsers() {
        User admin = user(9L, "admin@contoh.id", "Admin", true);
        User first = user(1L, "rina@contoh.id", "Rina", false);
        User second = user(2L, "budi@contoh.id", "Budi", false);

        when(userRepository.findByActiveTrueOrderByFullNameAsc())
                .thenReturn(List.of(first, second));
        when(dailyLogRepository.findByUserIdInAndLogDate(
                List.of(1L, 2L),
                LocalDate.now(clock)
        )).thenReturn(List.of());
        when(dailyLogRepository.countByUserIdInAndStatus(
                List.of(1L, 2L),
                "MENUNGGU"
        )).thenReturn(List.of());

        List<TeamMemberResponse> result = service.getTeam(admin, TeamScope.ADMIN);

        assertEquals(2, result.size());
        verify(userRepository).findByActiveTrueOrderByFullNameAsc();
    }

    @Test
    void adminWhoIsAlsoSupervisorGetsOnlyOwnTeamForAtasanScope() {
        User adminSupervisor = user(9L, "atasan.admin@contoh.id", "Admin Atasan", true);
        User member = user(1L, "rina@contoh.id", "Rina", false);

        when(userRepository.findByEmailAtasanIgnoreCaseAndActiveTrueOrderByFullNameAsc(
                "atasan.admin@contoh.id"
        )).thenReturn(List.of(member));
        when(dailyLogRepository.findByUserIdInAndLogDate(List.of(1L), LocalDate.now(clock)))
                .thenReturn(List.of());
        when(dailyLogRepository.countByUserIdInAndStatus(List.of(1L), "MENUNGGU"))
                .thenReturn(List.of());

        List<TeamMemberResponse> result = service.getTeam(adminSupervisor, TeamScope.ATASAN);

        assertEquals(1, result.size());
        assertEquals(1L, result.get(0).userId());
        verify(userRepository, never()).findByActiveTrueOrderByFullNameAsc();
    }

    @Test
    void todayStatusUsesUnionDurationAndPendingDays() {
        User supervisor = user(10L, "atasan@contoh.id", "Atasan", false);
        User member = user(1L, "rina@contoh.id", "Rina", false);
        DailyLog todayLog = dailyLog(4L, 1L, "MENUNGGU", List.of(
                task(540, (short) 60),  // 09:00
                task(570, (short) 60)   // 09:30
        ));
        PendingDayCountProjection pending = pending(1L, 2L);

        when(userRepository.findByEmailAtasanIgnoreCaseAndActiveTrueOrderByFullNameAsc(
                "atasan@contoh.id"
        )).thenReturn(List.of(member));
        when(dailyLogRepository.findByUserIdInAndLogDate(List.of(1L), LocalDate.now(clock)))
                .thenReturn(List.of(todayLog));
        when(dailyLogRepository.countByUserIdInAndStatus(List.of(1L), "MENUNGGU"))
                .thenReturn(List.of(pending));

        TeamMemberResponse response = service.getTeam(supervisor, TeamScope.ATASAN).get(0);

        assertEquals(4L, response.dailyLogId());
        assertEquals("MENUNGGU", response.status());
        assertEquals(90, response.totalDurationMinutes());
        assertEquals(2L, response.pendingDays());
    }

    @Test
    void customDateUsesLogOnThatDate() {
        User supervisor = user(10L, "atasan@contoh.id", "Atasan", false);
        User member = user(1L, "rina@contoh.id", "Rina", false);
        LocalDate date = LocalDate.of(2026, 11, 9);
        DailyLog selectedLog = dailyLog(7L, 1L, "MENUNGGU", List.of(
                task(540, (short) 60),
                task(570, (short) 60)
        ));

        when(userRepository.findByEmailAtasanIgnoreCaseAndActiveTrueOrderByFullNameAsc(
                "atasan@contoh.id"
        )).thenReturn(List.of(member));
        when(dailyLogRepository.findByUserIdInAndLogDate(List.of(1L), date))
                .thenReturn(List.of(selectedLog));
        when(dailyLogRepository.countByUserIdInAndStatus(List.of(1L), "MENUNGGU"))
                .thenReturn(List.of());

        TeamMemberResponse response = service.getTeam(supervisor, TeamScope.ATASAN, date).get(0);

        assertEquals(date, response.date());
        assertEquals(7L, response.dailyLogId());
        assertEquals("MENUNGGU", response.status());
        assertEquals(90, response.totalDurationMinutes());
        verify(dailyLogRepository).findByUserIdInAndLogDate(List.of(1L), date);
    }

    @Test
    void rejectsDateAfterToday() {
        User supervisor = user(10L, "atasan@contoh.id", "Atasan", false);
        User member = user(1L, "rina@contoh.id", "Rina", false);

        when(userRepository.findByEmailAtasanIgnoreCaseAndActiveTrueOrderByFullNameAsc(
                "atasan@contoh.id"
        )).thenReturn(List.of(member));

        ResponseStatusException error = assertThrows(
                ResponseStatusException.class,
                () -> service.getTeam(supervisor, TeamScope.ATASAN, LocalDate.of(2026, 11, 12))
        );

        assertEquals(HttpStatus.BAD_REQUEST, error.getStatusCode());
        verify(dailyLogRepository, never()).findByUserIdInAndLogDate(any(), any());
    }

    @Test
    void emptyTeamReturnsEmptyList() {
        User supervisor = user(10L, "atasan@contoh.id", "Atasan", false);

        when(userRepository.findByEmailAtasanIgnoreCaseAndActiveTrueOrderByFullNameAsc(
                "atasan@contoh.id"
        )).thenReturn(List.of());

        List<TeamMemberResponse> result = service.getTeam(supervisor, TeamScope.ATASAN);

        assertEquals(List.of(), result);
    }

    @Test
    void supervisorGetsPendingDaysForOwnTeam() {
        User supervisor = user(10L, "atasan@contoh.id", "Atasan", false);
        User member = user(1L, "rina@contoh.id", "Rina", false);
        OffsetDateTime submittedAt = OffsetDateTime.parse("2026-11-11T10:00:00+07:00");
        DailyLog waitingLog = dailyLog(4L, 1L, "MENUNGGU", List.of(task(540, (short) 60)));
        when(waitingLog.getSubmittedAt()).thenReturn(submittedAt);
        when(waitingLog.isAutoSubmitted()).thenReturn(true);
        when(userRepository.findByEmailAtasanIgnoreCaseAndActiveTrueOrderByFullNameAsc(
                "atasan@contoh.id"
        )).thenReturn(List.of(member));
        when(dailyLogRepository.findPendingByUserIds(List.of(1L), "MENUNGGU"))
                .thenReturn(List.of(waitingLog));

        List<PendingDayResponse> result = service.getPendingDays(supervisor, null);

        assertEquals(1, result.size());
        assertEquals(1L, result.get(0).userId());
        assertEquals(4L, result.get(0).dailyLogId());
        assertEquals(60, result.get(0).totalDurationMinutes());
        assertEquals(submittedAt, result.get(0).submittedAt());
        assertTrue(result.get(0).autoSubmitted());
        verify(userRepository, never()).findByActiveTrueOrderByFullNameAsc();
    }

    @Test
    void adminGetsPendingDaysForAllActiveUsers() {
        User admin = user(9L, "admin@contoh.id", "Admin", true);
        User first = user(1L, "rina@contoh.id", "Rina", false);
        when(userRepository.findByActiveTrueOrderByFullNameAsc()).thenReturn(List.of(first));
        when(dailyLogRepository.findPendingByUserIds(List.of(1L), "MENUNGGU"))
                .thenReturn(List.of());

        List<PendingDayResponse> result = service.getPendingDays(admin, null);

        assertEquals(List.of(), result);
        verify(userRepository).findByActiveTrueOrderByFullNameAsc();
    }

    @Test
    void explicitMemberLimitsPendingDays() {
        User admin = user(9L, "admin@contoh.id", "Admin", true);
        User member = user(1L, "rina@contoh.id", "Rina", false);
        when(dailyLogRepository.findPendingByUserIds(List.of(1L), "MENUNGGU"))
                .thenReturn(List.of());

        service.getPendingDays(admin, member);

        verify(userRepository, never()).findByActiveTrueOrderByFullNameAsc();
        verify(userRepository, never())
                .findByEmailAtasanIgnoreCaseAndActiveTrueOrderByFullNameAsc(any());
    }

    private User user(Long id, String email, String fullName, boolean admin) {
        User user = mock(User.class);
        when(user.getId()).thenReturn(id);
        when(user.getEmail()).thenReturn(email);
        when(user.getFullName()).thenReturn(fullName);
        when(user.isAdmin()).thenReturn(admin);
        return user;
    }

    private DailyLog dailyLog(Long id, Long userId, String status, List<LogTask> tasks) {
        DailyLog dailyLog = mock(DailyLog.class);
        when(dailyLog.getId()).thenReturn(id);
        when(dailyLog.getUserId()).thenReturn(userId);
        when(dailyLog.getStatus()).thenReturn(status);
        when(dailyLog.getTasks()).thenReturn(tasks);
        return dailyLog;
    }

    private LogTask task(Integer startMinute, short durationMinutes) {
        LogTask task = mock(LogTask.class);
        when(task.getStartMinute()).thenReturn(startMinute);
        when(task.getDurationMinutes()).thenReturn(durationMinutes);
        return task;
    }

    private PendingDayCountProjection pending(Long userId, long total) {
        PendingDayCountProjection projection = mock(PendingDayCountProjection.class);
        when(projection.getUserId()).thenReturn(userId);
        when(projection.getTotal()).thenReturn(total);
        return projection;
    }
}
