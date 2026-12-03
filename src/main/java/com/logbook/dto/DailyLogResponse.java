
package com.logbook.dto;

import com.logbook.entity.DailyLog;
import com.logbook.entity.LogTask;

import com.logbook.project.ProjectDto;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

public record DailyLogResponse(
        Long id,
        Long userId,
        LocalDate logDate,
        String status,
        OffsetDateTime submittedAt,
        String rejectionReason,
        String revisionReason,
        Long decidedByUserId,
        OffsetDateTime decidedAt,
        boolean autoSubmitted,
        boolean editable,
        OffsetDateTime deadline,
        Integer totalDurationMinutes,
        List<ProjectResponse> projects,
        List<TaskResponse> tasks,
        DayInfoResponse day
) {

    public static DailyLogResponse from(
            DailyLog dailyLog,
            boolean editable,
            OffsetDateTime deadline
    ) {
        return from(dailyLog, editable, deadline, DayInfoResponse.none(), Map.of());
    }

    public static DailyLogResponse from(
            DailyLog dailyLog,
            boolean editable,
            OffsetDateTime deadline,
            DayInfoResponse day
    ) {
        return from(dailyLog, editable, deadline, day, Map.of());
    }

    public static DailyLogResponse from(
            DailyLog dailyLog,
            boolean editable,
            OffsetDateTime deadline,
            DayInfoResponse day,
            Map<Long, ProjectDto> projectInfo
    ) {
        List<LogTask> logTasks = dailyLog.getTasks();

        List<TaskResponse> tasks = logTasks.stream()
                .map(t -> {
                    ProjectDto p = t.getProjectId() == null
                            ? null
                            : projectInfo.get(t.getProjectId());
                    if (p != null) {
                        return TaskResponse.from(t, p.project_name(), p.client_name(), p.color());
                    }
                    return TaskResponse.from(t);
                })
                .toList();

        // Mengelompokkan task berdasarkan proyek.
        Map<Long, List<LogTask>> groupedTasks = new TreeMap<>();

        for (LogTask task : logTasks) {
            // Istirahat tidak memiliki proyek dan bukan merupakan pekerjaan.
            if (task.getProjectId() == null || task.getWorkStatusId() == null) {
                continue;
            }
            groupedTasks
                    .computeIfAbsent(task.getProjectId(), key -> new ArrayList<>())
                    .add(task);
        }

        // Menghitung subtotal masing-masing proyek.
        List<ProjectResponse> projects = groupedTasks.entrySet()
                .stream()
                .map(entry -> {
                    Long pid = entry.getKey();
                    ProjectDto p = projectInfo.get(pid);
                    String name = p != null ? p.project_name() : "Proyek " + pid;
                    String clientName = p != null ? p.client_name() : null;
                    String color = p != null ? p.color() : "#94a3b8";
                    
                    return new ProjectResponse(
                        pid,
                        name,
                        clientName,
                        color,
                        calculateUnionDuration(entry.getValue()),
                        entry.getValue().stream()
                                .map(t -> {
                                    if (p != null) {
                                        return TaskResponse.from(t, p.project_name(), p.client_name(), p.color());
                                    }
                                    return TaskResponse.from(t);
                                })
                                .toList()
                    );
                })
                .toList();

        // Menghitung total seluruh task tanpa menghitung
        // waktu yang bertumpang tindih lebih dari sekali.
        int totalDuration = calculateUnionDuration(logTasks);

        return new DailyLogResponse(
                dailyLog.getId(),
                dailyLog.getUserId(),
                dailyLog.getLogDate(),
                dailyLog.getStatus(),
                dailyLog.getSubmittedAt(),
                dailyLog.getRejectionReason(),
                dailyLog.getRevisionReason(),
                dailyLog.getDecidedByUserId(),
                dailyLog.getDecidedAt(),
                dailyLog.isAutoSubmitted(),
                editable,
                deadline,
                totalDuration,
                projects,
                tasks,
                day
        );
    }

    /**
     * Menghitung total durasi berdasarkan union rentang waktu.
     * Rentang waktu yang saling bertumpang tindih hanya dihitung sekali.
     * startMinute mendukung 0-2879 untuk task lintas tengah malam.
     */
    public static int calculateUnionDuration(List<LogTask> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return 0;
        }

        List<TimeInterval> intervals = tasks.stream()
                .filter(task -> task.getProjectId() != null && task.getWorkStatusId() != null)
                .map(task -> {
                    int start = task.getStartMinute();
                    int end = start + task.getDurationMinutes().intValue();

                    return new TimeInterval(start, end);
                })
                .sorted(Comparator.comparingInt(TimeInterval::start))
                .toList();

        if (intervals.isEmpty()) {
            return 0;
        }

        int total = 0;
        int currentStart = intervals.get(0).start();
        int currentEnd = intervals.get(0).end();

        for (int i = 1; i < intervals.size(); i++) {
            TimeInterval next = intervals.get(i);

            if (next.start() <= currentEnd) {
                // Rentang bertumpang tindih atau bersambungan.
                currentEnd = Math.max(currentEnd, next.end());
            } else {
                total += currentEnd - currentStart;

                currentStart = next.start();
                currentEnd = next.end();
            }
        }

        // Menambahkan rentang terakhir.
        total += currentEnd - currentStart;

        return total;
    }

    private record TimeInterval(int start, int end) {
    }

    public record ProjectResponse(
            Long projectId,
            String projectName,
            String clientName,
            String color,
            Integer subtotalMinutes,
            List<TaskResponse> tasks
    ) {
    }

    public record TaskResponse(
            Long id,
            Long projectId,
            String projectName,
            String clientName,
            String color,
            Short taskTypeId,
            Short workStatusId,
            String ticket,
            Integer startMinute,
            String startTime,
            Short durationMinutes,
            String summary,
            String obstacle
    ) {
        public static TaskResponse from(LogTask task) {
            return from(task, null, null, null);
        }

        public static TaskResponse from(LogTask task, String projectName, String clientName, String color) {
            Integer sm = task.getStartMinute();
            String st = null;
            if (sm != null) {
                int m = ((sm % 1440) + 1440) % 1440;
                st = String.format("%02d:%02d", m / 60, m % 60);
            }
            return new TaskResponse(
                    task.getId(),
                    task.getProjectId(),
                    projectName,
                    clientName,
                    color,
                    task.getTaskTypeId(),
                    task.getWorkStatusId(),
                    task.getTicket(),
                    sm,
                    st,
                    task.getDurationMinutes(),
                    task.getSummary(),
                    task.getObstacle()
            );
        }
    }
}
