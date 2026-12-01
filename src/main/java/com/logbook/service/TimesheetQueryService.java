package com.logbook.service;

import com.logbook.dto.TimesheetDayDTO;
import com.logbook.dto.TimesheetExportDTO;
import com.logbook.dto.TimesheetSummaryDTO;
import com.logbook.entity.DailyLog;
import com.logbook.entity.LogTask;
import com.logbook.entity.User;
import com.logbook.repository.DailyLogRepository;
import com.logbook.repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class TimesheetQueryService {

    private final DailyLogRepository dailyLogRepository;
    private final UserRepository userRepository;

    public TimesheetQueryService(DailyLogRepository dailyLogRepository, UserRepository userRepository) {
        this.dailyLogRepository = dailyLogRepository;
        this.userRepository = userRepository;
    }

    public List<TimesheetExportDTO> getDataForExport(
            Object currentUser,
            LocalDate periodStart,
            LocalDate periodEnd,
            Long talentIdRequest
    ) {
        List<TimesheetExportDTO> resultList = new ArrayList<>();

        // 1. Dapatkan User yang sedang login dari SecurityContext / principal
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            throw new RuntimeException("User login tidak ditemukan");
        }

        String principalName = auth.getName();
        User userLogin = resolveLoginUser(principalName, currentUser)
                .orElseThrow(() -> new RuntimeException("User login tidak ditemukan"));

        Long targetUserId = (talentIdRequest != null) ? talentIdRequest : userLogin.getId();

        User targetUser = userRepository.findById(targetUserId)
                .orElseThrow(() -> new RuntimeException("Data user yang mau diexport tidak ditemukan"));

        // 2. Ambil data dari Database
        List<DailyLog> listDailyLog = dailyLogRepository.findByUserIdAndLogDateBetween(
                targetUserId, periodStart, periodEnd
        );

        // 3. Siapkan Data Header Excel
        TimesheetExportDTO data = new TimesheetExportDTO();
        data.setConsultantName(targetUser.getFullName());
        data.setPositionClient("Frontend - NTT - BCA");
        data.setPeriodText(periodStart.toString() + " - " + periodEnd.toString());
        data.setTalentName(targetUser.getFullName());
        data.setApproverName("Reggie Pahlewi");
        data.setExportDate(LocalDate.now());

        // 4. Kelompokkan data berdasarkan logDate
        Map<LocalDate, List<DailyLog>> logsPerDate = listDailyLog.stream()
                .collect(Collectors.groupingBy(DailyLog::getLogDate));

        List<TimesheetDayDTO> days = new ArrayList<>();
        LocalDate currentDate = periodStart;
        int totalAttendance = 0;

        // 5. Looping tanggal
        while (!currentDate.isAfter(periodEnd)) {
            List<DailyLog> dailyLogsHariIni = logsPerDate.getOrDefault(currentDate, new ArrayList<>());

            String startStr = "-";
            String endStr = "-";
            String totalHourStr = "";
            StringBuilder remarks = new StringBuilder();

            if (!dailyLogsHariIni.isEmpty()) {
                DailyLog dailyLog = dailyLogsHariIni.get(0);
                List<LogTask> tasks = dailyLog.getTasks();

                if (tasks != null && !tasks.isEmpty()) {
                    int minStart = Integer.MAX_VALUE;
                    int maxEnd = Integer.MIN_VALUE;
                    int totalDurationMinutes = 0;

                    for (LogTask task : tasks) {
                        if (task.getStartMinute() != null) {
                            int startM = task.getStartMinute();
                            int duration = task.getDurationMinutes() != null ? task.getDurationMinutes() : 0;
                            int endM = startM + duration;

                            if (startM < minStart) minStart = startM;
                            if (endM > maxEnd) maxEnd = endM;

                            totalDurationMinutes += duration;
                        }

                        if (remarks.length() > 0) remarks.append("\n");
                        remarks.append("- ").append(task.getSummary() != null ? task.getSummary() : "Task tanpa judul");
                    }

                    if (minStart != Integer.MAX_VALUE) {
                        startStr = formatMenitKeJam(minStart);
                        endStr = formatMenitKeJam(maxEnd);
                        totalHourStr = String.format("%02d:%02d", totalDurationMinutes / 60, totalDurationMinutes % 60);
                        totalAttendance++;
                    }
                } else {
                    totalAttendance++;
                    remarks.append("- (Tidak ada detail task)");
                }
            }

            days.add(new TimesheetDayDTO(currentDate, startStr, endStr, totalHourStr, remarks.toString()));
            currentDate = currentDate.plusDays(1);
        }

        data.setDays(days);

        // 6. Set Summary
        TimesheetSummaryDTO summary = new TimesheetSummaryDTO();
        summary.setWorkDays(totalAttendance);
        summary.setHolidays(0);
        summary.setSickDays(0);
        summary.setLeaveDays(0);
        summary.setAbsentDays(0);
        summary.setAttendanceDays(totalAttendance);
        summary.setAttendancePercent(totalAttendance > 0 ? 100 : 0);
        data.setSummary(summary);

        resultList.add(data);
        return resultList;
    }

    private Optional<User> resolveLoginUser(String principalName, Object currentUser) {
        if (principalName != null && !principalName.isBlank()) {
            // Jika principalName berupa ID angka (Long)
            if (principalName.matches("\\d+")) {
                Optional<User> byId = userRepository.findById(Long.parseLong(principalName));
                if (byId.isPresent()) {
                    return byId;
                }
            }

            // Jika principalName berupa email
            Optional<User> byActiveEmail = userRepository.findByEmailIgnoreCaseAndActiveTrue(principalName.trim());
            if (byActiveEmail.isPresent()) {
                return byActiveEmail;
            }
        }

        // Fallback jika currentUser berupa User langsung
        if (currentUser instanceof User u) {
            return Optional.of(u);
        }

        return Optional.empty();
    }

    private String formatMenitKeJam(int totalMenit) {
        int jam = totalMenit / 60;
        int menit = totalMenit % 60;
        return String.format("%02d:%02d", jam, menit);
    }
}