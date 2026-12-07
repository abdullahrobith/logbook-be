package com.logbook.dto;

import com.logbook.entity.Notification;

import java.time.LocalDate;
import java.time.OffsetDateTime;

public record NotificationResponse(
        Long id,
        String type,
        String title,
        String message,
        String link,
        boolean read,
        LocalDate logDate,
        Long dailyLogId,
        OffsetDateTime createdAt
) {
    public static NotificationResponse from(Notification n) {
        return new NotificationResponse(
                n.getId(),
                n.getType(),
                n.getTitle(),
                n.getMessage(),
                n.getLink(),
                n.isRead(),
                n.getLogDate(),
                n.getDailyLogId(),
                n.getCreatedAt()
        );
    }
}
