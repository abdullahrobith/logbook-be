package com.logbook.service;

import com.logbook.project.ProjectDto;
import com.logbook.project.ProjectRepository;
import com.logbook.dto.DayDto;
import com.logbook.dto.DailyLogResponse;
import com.logbook.entity.DailyLog;
import com.logbook.entity.LogTask;
import com.logbook.exception.ApiException;
import com.logbook.repository.DailyLogRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class DailyLogService {

    private static final short DEFAULT_WORK_SCHEDULE_ID = 1;
    private static final String STATUS_DRAFT = "DRAF";
    private static final String STATUS_WAITING = "MENUNGGU";
    private static final String STATUS_REJECTED = "DITOLAK";
    private static final String STATUS_MISSED = "TERLEWAT";

    private final DailyLogRepository dailyLogRepository;
    private final DeadlineService deadlineService;
    private final CalendarService calendarService;
    private final DayDtoMapper dayDtoMapper;
    private final ProjectRepository projectRepository;
    private final Clock clock;
    private final NotificationService notificationService;

    @Autowired
    public DailyLogService(
            DailyLogRepository dailyLogRepository,
            DeadlineService deadlineService,
            CalendarService calendarService,
            DayDtoMapper dayDtoMapper,
            ProjectRepository projectRepository,
            Clock clock,
            @Autowired(required = false) NotificationService notificationService
    ) {
        this.dailyLogRepository = dailyLogRepository;
        this.deadlineService = deadlineService;
        this.calendarService = calendarService;
        this.dayDtoMapper = dayDtoMapper;
        this.projectRepository = projectRepository;
        this.clock = clock;
        this.notificationService = notificationService;
    }

    public DailyLogService(
            DailyLogRepository dailyLogRepository,
            DeadlineService deadlineService,
            CalendarService calendarService,
            Clock clock
    ) {
        this(dailyLogRepository, deadlineService, calendarService, null, null, clock, null);
    }

    @Transactional(readOnly = true)
    public DailyLogResponse getDailyLog(Long userId, LocalDate date) {
        return toResponse(getOrThrow(userId, date));
    }

    @Transactional(readOnly = true)
    public DayDto getDay(Long userId, LocalDate date) {
        return dayDtoMapper.toDayDto(getOrThrow(userId, date));
    }

    @Transactional
    public DailyLogResponse createDailyLog(Long userId, LocalDate date) {
        return toResponse(getOrCreateEntity(userId, date));
    }

    @Transactional
    public DayDto createDay(Long userId, LocalDate date) {
        return dayDtoMapper.toDayDto(getOrCreateEntity(userId, date));
    }

    @Transactional(readOnly = true)
    public DailyLog getOrThrow(Long userId, LocalDate date) {
        return dailyLogRepository
                .findByUserIdAndLogDate(userId, date)
                .orElseThrow(() -> {
                    log.debug("Daily Log User ID {} tanggal {} tidak ditemukan", userId, date);
                    return new ApiException(
                            HttpStatus.NOT_FOUND,
                            "Daily log tidak ditemukan"
                    );
                });
    }

    @Transactional
    public DailyLog getOrCreateEntity(Long userId, LocalDate date) {
        return dailyLogRepository.findByUserIdAndLogDate(userId, date)
                .map(this::reopenMissedDayEntityIfAllowed)
                .orElseGet(() -> {
                    requireEditableDay(userId, date, "dibuat", null);

                    log.info("Membuat Daily Log baru berstatus DRAF untuk User ID {} tanggal {}",
                            userId, date);

                    OffsetDateTime now = OffsetDateTime.now(clock);
                    dailyLogRepository.insertDraftIfAbsent(
                            userId,
                            date,
                            DEFAULT_WORK_SCHEDULE_ID,
                            STATUS_DRAFT,
                            now
                    );

                    DailyLog created = dailyLogRepository.findByUserIdAndLogDate(userId, date)
                            .orElseThrow(() -> new ApiException(
                                    HttpStatus.INTERNAL_SERVER_ERROR,
                                    "Daily log gagal dibuat"
                            ));

                    log.info("Berhasil membuat Daily Log ID {} untuk User ID {} tanggal {}",
                            created.getId(), userId, date);
                    return created;
                });
    }

    @Transactional
    public DailyLogResponse submitDailyLog(Long userId, Long dailyLogId) {
        DailyLog dailyLog = dailyLogRepository.findByIdAndUserId(dailyLogId, userId)
                .orElseThrow(() -> {
                    log.warn("Gagal submit: Daily Log ID {} tidak ditemukan atau bukan milik User ID {}",
                            dailyLogId, userId);
                    return new ApiException(
                            HttpStatus.NOT_FOUND,
                            "Daily log tidak ditemukan"
                    );
                });

        return submitDailyLogEntity(dailyLog);
    }

    /**
     * Submit berdasarkan tanggal, sesuai kontrak SRS LBK-KRM-01
     * ({@code POST /api/days/{date}/submit}). Palang pemeriksaan sebelum kirim
     * ditangani {@link SubmitCheckService}.
     */
    @Transactional
    public DailyLogResponse submitDailyLogOn(Long userId, LocalDate date) {
        DailyLog dailyLog = dailyLogRepository.findByUserIdAndLogDate(userId, date)
                .orElseThrow(() -> {
                    log.warn("Gagal submit: Daily Log tanggal {} tidak ditemukan untuk User ID {}",
                            date, userId);
                    return new ApiException(
                            HttpStatus.NOT_FOUND,
                            "Daily log tanggal " + date + " tidak ditemukan"
                    );
                });

        return submitDailyLogEntity(dailyLog);
    }

    private DailyLogResponse submitDailyLogEntity(DailyLog dailyLog) {
        Long dailyLogId = dailyLog.getId();
        Long userId = dailyLog.getUserId();

        if (STATUS_WAITING.equalsIgnoreCase(dailyLog.getStatus())) {
            log.info("Daily Log ID {} sudah berstatus MENUNGGU, submit diabaikan", dailyLogId);
            return toResponse(dailyLog);
        }

        requireEditableDay(userId, dailyLog.getLogDate(), "dikirim", dailyLogId);

        // DRAF dikirim pertama kali; DITOLAK dikirim ulang setelah diperbaiki
        // (LBK-KRM-01).
        if (!STATUS_DRAFT.equalsIgnoreCase(dailyLog.getStatus())
                && !STATUS_REJECTED.equalsIgnoreCase(dailyLog.getStatus())) {
            log.warn("Gagal submit: Daily Log ID {} berstatus {}, bukan DRAF/DITOLAK",
                    dailyLogId, dailyLog.getStatus());
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Daily log tidak dapat dikirim pada status saat ini"
            );
        }

        if (dailyLog.getTasks() == null || dailyLog.getTasks().isEmpty()) {
            log.warn("Gagal submit: Daily Log ID {} belum memiliki task", dailyLogId);
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Daily log belum memiliki task untuk dikirim"
            );
        }

        dailyLog.submit(OffsetDateTime.now(clock));
        DailyLog saved = dailyLogRepository.save(dailyLog);

        log.info("Berhasil submit Daily Log ID {} tanggal {} milik User ID {}",
                saved.getId(), saved.getLogDate(), userId);
        if (notificationService != null) {
            notificationService.notifySubmitted(saved);
        }
        return toResponse(saved);
    }

    @Transactional
    public DailyLogResponse withdrawDailyLog(Long userId, Long dailyLogId) {
        DailyLog dailyLog = dailyLogRepository.findByIdAndUserId(dailyLogId, userId)
                .orElseThrow(() -> {
                    log.warn("Gagal withdraw: Daily Log ID {} tidak ditemukan atau bukan milik User ID {}",
                            dailyLogId, userId);
                    return new ApiException(
                            HttpStatus.NOT_FOUND,
                            "Daily log tidak ditemukan"
                    );
                });

        if (STATUS_DRAFT.equalsIgnoreCase(dailyLog.getStatus())) {
            log.info("Daily Log ID {} sudah berstatus DRAF, withdraw diabaikan", dailyLogId);
            return toResponse(dailyLog);
        }

        requireEditableDay(userId, dailyLog.getLogDate(), "ditarik", dailyLogId);

        if (!STATUS_WAITING.equalsIgnoreCase(dailyLog.getStatus())) {
            log.warn("Gagal withdraw: Daily Log ID {} berstatus {}, bukan MENUNGGU",
                    dailyLogId, dailyLog.getStatus());
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Daily log tidak dapat ditarik pada status saat ini"
            );
        }

        dailyLog.withdraw(OffsetDateTime.now(clock));
        DailyLog saved = dailyLogRepository.save(dailyLog);

        log.info("Berhasil withdraw Daily Log ID {} tanggal {} milik User ID {}",
                saved.getId(), saved.getLogDate(), userId);
        return toResponse(saved);
    }

    private DailyLogResponse toResponse(DailyLog dailyLog) {
        Set<Long> projectIds = dailyLog.getTasks().stream()
                .map(LogTask::getProjectId)
                .filter(pid -> pid != null)
                .collect(Collectors.toSet());
        
        Map<Long, ProjectDto> projectInfo = projectRepository.findAllProjectInfoByIds(projectIds).stream()
                .collect(Collectors.toMap(ProjectDto::project_id, p -> p, (a, b) -> a));

        return DailyLogResponse.from(
                dailyLog,
                deadlineService.isEditable(
                        dailyLog.getUserId(),
                        dailyLog.getStatus(),
                        dailyLog.getLogDate()
                ),
                deadlineService.deadlineFor(dailyLog.getUserId(), dailyLog.getLogDate()),
                calendarService.describe(dailyLog.getUserId(), dailyLog.getLogDate()),
                projectInfo
        );
    }

    public DayDto toDayDto(DailyLog dailyLog) {
        if (dayDtoMapper == null) {
            throw new IllegalStateException("DayDtoMapper is not configured");
        }
        return dayDtoMapper.toDayDto(dailyLog);
    }

    /**
     * Saat aturan batas hari dimatikan, hari TERLEWAT boleh diisi kembali dan
     * berubah menjadi DRAF (OCD 5.3.6).
     */

    private DailyLog reopenMissedDayEntityIfAllowed(DailyLog dailyLog) {
        if (!deadlineService.isActive()
                && STATUS_MISSED.equalsIgnoreCase(dailyLog.getStatus())) {
            dailyLog.reopenAsDraft(OffsetDateTime.now(clock));
            DailyLog saved = dailyLogRepository.save(dailyLog);

            log.info("Daily Log ID {} tanggal {} dibuka kembali dari TERLEWAT menjadi DRAF "
                            + "karena aturan batas hari nonaktif",
                    saved.getId(), saved.getLogDate());

            return saved;
        }

        return dailyLog;
    }

    private void requireEditableDay(
            Long userId,
            LocalDate date,
            String action,
            Long dailyLogId
    ) {
        String dailyLogLabel = dailyLogId == null ? "" : " ID " + dailyLogId;

        if (deadlineService.isPastDeadline(userId, date)) {
            log.warn("Gagal {} Daily Log{}: batas hari tanggal {} sudah lewat",
                    action, dailyLogLabel, date);
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Batas hari sudah lewat. Daily Log tanggal " + date
                            + " tidak dapat " + action + "."
            );
        }

        if (deadlineService.isFutureDay(userId, date)) {
            log.warn("Gagal {} Daily Log{}: tanggal {} belum tiba",
                    action, dailyLogLabel, date);
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Tanggal " + date + " belum tiba. Daily Log hanya dapat " + action
                            + " pada tanggal hari ini."
            );
        }
    }
}