package com.logbook.service;

import com.logbook.dto.TimesheetDayDTO;
import com.logbook.dto.TimesheetExportDTO;
import com.logbook.dto.TimesheetSummaryDTO;
import com.logbook.entity.DailyLog;
import com.logbook.entity.Holiday;
import com.logbook.entity.Leave;
import com.logbook.entity.LogTask;
import com.logbook.entity.User;
import com.logbook.repository.DailyLogRepository;
import com.logbook.repository.HolidayRepository;
import com.logbook.repository.LeaveRepository;
import com.logbook.repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class TimesheetQueryService {

    private static final DateTimeFormatter PERIOD_DATE = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.forLanguageTag("id-ID"));

    private final DailyLogRepository dailyLogRepository;
    private final UserRepository userRepository;
    private final HolidayRepository holidayRepository;
    private final LeaveRepository leaveRepository;

    public TimesheetQueryService(
            DailyLogRepository dailyLogRepository,
            UserRepository userRepository,
            HolidayRepository holidayRepository,
            LeaveRepository leaveRepository
    ) {
        this.dailyLogRepository = dailyLogRepository;
        this.userRepository = userRepository;
        this.holidayRepository = holidayRepository;
        this.leaveRepository = leaveRepository;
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
        data.setPositionClient(resolvePositionClient(targetUser));
        data.setPeriodText(formatPeriod(periodStart, periodEnd));
        data.setTalentName(targetUser.getFullName());
        data.setApproverName(resolveApproverName(targetUser));
        data.setExportDate(LocalDate.now());

        // 4. Kelompokkan data berdasarkan logDate
        Map<LocalDate, List<DailyLog>> logsPerDate = listDailyLog.stream()
                .collect(Collectors.groupingBy(DailyLog::getLogDate));

        List<TimesheetDayDTO> days = new ArrayList<>();
        LocalDate currentDate = periodStart;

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
                    }
                } else {
                    remarks.append("- (Tidak ada detail task)");
                }
            }

            days.add(new TimesheetDayDTO(currentDate, startStr, endStr, totalHourStr, remarks.toString()));
            currentDate = currentDate.plusDays(1);
        }

        data.setDays(days);

        // 6. Set Summary
        TimesheetSummaryDTO summary = buildSummary(targetUser.getId(), periodStart, periodEnd, logsPerDate);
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

    private TimesheetSummaryDTO buildSummary(
            Long userId,
            LocalDate periodStart,
            LocalDate periodEnd,
            Map<LocalDate, List<DailyLog>> logsPerDate
    ) {
        Set<LocalDate> holidayDates = holidayRepository
                .findByHolidayDateBetweenOrderByHolidayDate(periodStart, periodEnd)
                .stream()
                .map(Holiday::getHolidayDate)
                .collect(Collectors.toCollection(HashSet::new));

        List<Leave> leaves = leaveRepository.findOverlappingForUser(userId, periodStart, periodEnd);

        int workDays = 0;
        int holidays = 0;
        int leaveDays = 0;
        int attendanceDays = 0;

        LocalDate currentDate = periodStart;
        while (!currentDate.isAfter(periodEnd)) {
            boolean weekend = currentDate.getDayOfWeek() == DayOfWeek.SATURDAY
                    || currentDate.getDayOfWeek() == DayOfWeek.SUNDAY;
            boolean holiday = holidayDates.contains(currentDate);
            boolean leave = isLeaveDay(leaves, currentDate);
            boolean attended = hasAttendance(logsPerDate.get(currentDate));

            if (holiday) {
                holidays++;
            } else if (leave) {
                leaveDays++;
            } else if (!weekend) {
                workDays++;
                if (attended) {
                    attendanceDays++;
                }
            }

            currentDate = currentDate.plusDays(1);
        }

        int absentDays = Math.max(workDays - attendanceDays, 0);
        int attendancePercent = workDays > 0
                ? (int) Math.round((attendanceDays * 100.0) / workDays)
                : 0;

        TimesheetSummaryDTO summary = new TimesheetSummaryDTO();
        summary.setWorkDays(workDays);
        summary.setHolidays(holidays);
        summary.setSickDays(0); // Belum ada kategori sakit di data logbook.
        summary.setLeaveDays(leaveDays);
        summary.setAbsentDays(absentDays);
        summary.setAttendanceDays(attendanceDays);
        summary.setAttendancePercent(attendancePercent);
        return summary;
    }

    private boolean isLeaveDay(List<Leave> leaves, LocalDate date) {
        for (Leave leave : leaves) {
            if (leave.covers(date)) {
                return true;
            }
        }
        return false;
    }

    private boolean hasAttendance(List<DailyLog> dailyLogs) {
        if (dailyLogs == null || dailyLogs.isEmpty()) {
            return false;
        }

        for (DailyLog dailyLog : dailyLogs) {
            List<LogTask> tasks = dailyLog.getTasks();
            if (tasks != null && !tasks.isEmpty()) {
                return true;
            }
            // Daily log ada tetapi task belum terisi tetap dihitung sebagai catatan hari itu.
            if (dailyLog.getId() != null) {
                return true;
            }
        }
        return true;
    }

    private String resolveApproverName(User targetUser) {
        String emailAtasan = targetUser.getEmailAtasan();
        if (emailAtasan == null || emailAtasan.isBlank()) {
            return "-";
        }

        return userRepository.findByEmailIgnoreCase(emailAtasan.trim())
                .map(User::getFullName)
                .filter(name -> name != null && !name.isBlank())
                .orElse(emailAtasan.trim());
    }

    private String resolvePositionClient(User targetUser) {
        String jenis = targetUser.getJenis();
        if (jenis == null || jenis.isBlank()) {
            return "-";
        }
        return jenis.trim();
    }

    private String formatPeriod(LocalDate periodStart, LocalDate periodEnd) {
        return PERIOD_DATE.format(periodStart) + " - " + PERIOD_DATE.format(periodEnd);
    }
}