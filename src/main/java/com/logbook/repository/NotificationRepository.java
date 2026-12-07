package com.logbook.repository;

import com.logbook.entity.Notification;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, Long> {

    List<Notification> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    long countByUserIdAndReadFalse(Long userId);

    @Modifying
    @Query("update Notification n set n.read = true where n.userId = :userId and n.read = false")
    int markAllReadByUserId(@Param("userId") Long userId);

    @Modifying
    @Query(value = """
            INSERT INTO notifications
                (user_id, actor_user_id, daily_log_id, log_date, type, title, message, link, is_read, created_at)
            VALUES
                (:userId, NULL, :dailyLogId, :logDate, 'REMINDER_LOGBOOK', :title, :message, :link, false, NOW())
            ON CONFLICT (user_id, type, log_date) WHERE type = 'REMINDER_LOGBOOK' AND log_date IS NOT NULL
            DO NOTHING
            """, nativeQuery = true)
    int insertReminderIfAbsent(
            @Param("userId") Long userId,
            @Param("dailyLogId") Long dailyLogId,
            @Param("logDate") java.time.LocalDate logDate,
            @Param("title") String title,
            @Param("message") String message,
            @Param("link") String link
    );
}
