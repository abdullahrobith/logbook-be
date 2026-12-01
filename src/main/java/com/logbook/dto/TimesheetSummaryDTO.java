package com.logbook.dto;

public class TimesheetSummaryDTO {
    private int workDays;
    private int holidays;
    private int sickDays;
    private int leaveDays;
    private int absentDays;
    private int attendanceDays;
    private int attendancePercent;

    public TimesheetSummaryDTO() {}

    public int getWorkDays() { return workDays; }
    public void setWorkDays(int workDays) { this.workDays = workDays; }

    public int getHolidays() { return holidays; }
    public void setHolidays(int holidays) { this.holidays = holidays; }

    public int getSickDays() { return sickDays; }
    public void setSickDays(int sickDays) { this.sickDays = sickDays; }

    public int getLeaveDays() { return leaveDays; }
    public void setLeaveDays(int leaveDays) { this.leaveDays = leaveDays; }

    public int getAbsentDays() { return absentDays; }
    public void setAbsentDays(int absentDays) { this.absentDays = absentDays; }

    public int getAttendanceDays() { return attendanceDays; }
    public void setAttendanceDays(int attendanceDays) { this.attendanceDays = attendanceDays; }

    public int getAttendancePercent() { return attendancePercent; }
    public void setAttendancePercent(int attendancePercent) { this.attendancePercent = attendancePercent; }
}