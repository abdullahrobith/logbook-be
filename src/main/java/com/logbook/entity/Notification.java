package com.logbook.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.OffsetDateTime;

@Entity
@Table(name = "notifications")
public class Notification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "actor_user_id")
    private Long actorUserId;

    @Column(name = "daily_log_id")
    private Long dailyLogId;

    @Column(name = "log_date")
    private LocalDate logDate;

    @Column(name = "type", nullable = false, length = 40)
    private String type;

    @Column(name = "title", nullable = false, length = 160)
    private String title;

    @Column(name = "message", nullable = false, columnDefinition = "TEXT")
    private String message;

    @Column(name = "link", length = 255)
    private String link;

    @Column(name = "is_read", nullable = false)
    private boolean read;

    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    protected Notification() {}

    public Notification(Long userId, Long actorUserId, Long dailyLogId, LocalDate logDate,
                        String type, String title, String message, String link) {
        this.userId = userId;
        this.actorUserId = actorUserId;
        this.dailyLogId = dailyLogId;
        this.logDate = logDate;
        this.type = type;
        this.title = title;
        this.message = message;
        this.link = link;
        this.read = false;
        this.createdAt = OffsetDateTime.now();
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = OffsetDateTime.now();
    }

    public Long getId() { return id; }
    public Long getUserId() { return userId; }
    public Long getActorUserId() { return actorUserId; }
    public Long getDailyLogId() { return dailyLogId; }
    public LocalDate getLogDate() { return logDate; }
    public String getType() { return type; }
    public String getTitle() { return title; }
    public String getMessage() { return message; }
    public String getLink() { return link; }
    public boolean isRead() { return read; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setRead(boolean read) { this.read = read; }
}
