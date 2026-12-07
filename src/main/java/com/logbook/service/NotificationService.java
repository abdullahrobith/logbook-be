package com.logbook.service;

import com.logbook.dto.NotificationListResponse;
import com.logbook.dto.NotificationResponse;
import com.logbook.entity.DailyLog;
import com.logbook.entity.Notification;
import com.logbook.entity.User;
import com.logbook.repository.DailyLogRepository;
import com.logbook.repository.NotificationRepository;
import com.logbook.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
public class NotificationService {

    private static final DateTimeFormatter DATE_FMT =
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("id-ID"));

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final DailyLogRepository dailyLogRepository;

    public NotificationService(NotificationRepository notificationRepository,
                               UserRepository userRepository,
                               DailyLogRepository dailyLogRepository) {
        this.notificationRepository = notificationRepository;
        this.userRepository = userRepository;
        this.dailyLogRepository = dailyLogRepository;
    }

    @Transactional(readOnly = true)
    public NotificationListResponse list(Long userId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        List<NotificationResponse> items = notificationRepository
                .findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, safeLimit))
                .stream().map(NotificationResponse::from).toList();
        long unread = notificationRepository.countByUserIdAndReadFalse(userId);
        return new NotificationListResponse(unread, items);
    }

    @Transactional
    public void markAllRead(Long userId) {
        notificationRepository.markAllReadByUserId(userId);
    }

    @Transactional
    public void notifySubmitted(DailyLog dailyLog) {
        User owner = userRepository.findById(dailyLog.getUserId()).orElse(null);
        if (owner == null || owner.getEmailAtasan() == null || owner.getEmailAtasan().isBlank()) return;
        userRepository.findByEmailIgnoreCaseAndActiveTrue(owner.getEmailAtasan().trim()).ifPresent(supervisor -> {
            if (supervisor.getId().equals(owner.getId())) return;
            String date = formatDate(dailyLog.getLogDate());
            save(supervisor.getId(), owner.getId(), dailyLog, "LOG_SUBMITTED",
                    "Logbook menunggu review",
                    owner.getFullName() + " mengirim logbook tanggal " + date + " dan menunggu review Anda.",
                    "/atasan?tab=review&userId=" + owner.getId() + "&date=" + dailyLog.getLogDate());
        });
    }

    @Transactional
    public void notifyApproved(User actor, DailyLog dailyLog) {
        String date = formatDate(dailyLog.getLogDate());
        save(dailyLog.getUserId(), actor.getId(), dailyLog, "LOG_APPROVED",
                "Logbook disetujui",
                "Logbook tanggal " + date + " disetujui oleh " + actor.getFullName() + ".",
                "/?date=" + dailyLog.getLogDate());
    }

    @Transactional
    public void notifyRejected(User actor, DailyLog dailyLog, String reason) {
        String date = formatDate(dailyLog.getLogDate());
        String msg = "Logbook tanggal " + date + " ditolak oleh " + actor.getFullName() + "."
                + (reason == null || reason.isBlank() ? "" : " Alasan: " + reason.trim());
        save(dailyLog.getUserId(), actor.getId(), dailyLog, "LOG_REJECTED",
                "Logbook ditolak", msg, "/?date=" + dailyLog.getLogDate());
    }

    @Transactional
    public void notifyRevisionRequested(DailyLog dailyLog, String reason) {
        User owner = userRepository.findById(dailyLog.getUserId()).orElse(null);
        if (owner == null || owner.getEmailAtasan() == null || owner.getEmailAtasan().isBlank()) return;
        userRepository.findByEmailIgnoreCaseAndActiveTrue(owner.getEmailAtasan().trim()).ifPresent(supervisor -> {
            String date = formatDate(dailyLog.getLogDate());
            String msg = owner.getFullName() + " mengajukan perbaikan logbook tanggal " + date + "."
                    + (reason == null || reason.isBlank() ? "" : " Alasan: " + reason.trim());
            save(supervisor.getId(), owner.getId(), dailyLog, "REVISION_REQUESTED",
                    "Pengajuan perbaikan logbook", msg,
                    "/atasan?tab=review&userId=" + owner.getId() + "&date=" + dailyLog.getLogDate());
        });
    }

    @Transactional
    public void notifyRevisionApproved(User actor, DailyLog dailyLog) {
        String date = formatDate(dailyLog.getLogDate());
        save(dailyLog.getUserId(), actor.getId(), dailyLog, "REVISION_APPROVED",
                "Perbaikan disetujui",
                "Pengajuan perbaikan logbook tanggal " + date + " disetujui. Silakan perbarui logbook Anda.",
                "/?date=" + dailyLog.getLogDate());
    }

    @Transactional
    public void createMissedReminder(Long userId, DailyLog dailyLog) {
        String date = formatDate(dailyLog.getLogDate());
        notificationRepository.insertReminderIfAbsent(
                userId,
                dailyLog.getId(),
                dailyLog.getLogDate(),
                "Pengingat isi logbook",
                "Logbook tanggal " + date + " belum diisi dan ditandai terlewat. Segera lengkapi jika masih diperlukan.",
                "/?date=" + dailyLog.getLogDate()
        );
    }

    @Transactional
    public void notifyAutoSubmitted(DailyLog dailyLog) {
        String date = formatDate(dailyLog.getLogDate());
        save(dailyLog.getUserId(), null, dailyLog, "LOG_AUTO_SUBMITTED",
                "Logbook dikirim otomatis",
                "Logbook tanggal " + date + " dikirim otomatis karena melewati batas waktu.",
                "/?date=" + dailyLog.getLogDate());
    }

    private void save(Long targetUserId, Long actorUserId, DailyLog dailyLog,
                      String type, String title, String message, String link) {
        if (targetUserId == null) return;
        Notification n = new Notification(targetUserId, actorUserId,
                dailyLog == null ? null : dailyLog.getId(),
                dailyLog == null ? null : dailyLog.getLogDate(),
                type, title, message, link);
        notificationRepository.save(n);
    }

    private String formatDate(LocalDate date) {
        return date == null ? "-" : DATE_FMT.format(date);
    }
}
