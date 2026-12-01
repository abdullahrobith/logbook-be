package com.logbook.dto;

import java.time.LocalDate;

public class TimesheetDayDTO {
    private LocalDate date;
    private String start;
    private String end;
    private String totalHour;
    private String remarks;

    public TimesheetDayDTO() {}

    public TimesheetDayDTO(LocalDate date, String start, String end, String totalHour, String remarks) {
        this.date = date;
        this.start = start;
        this.end = end;
        this.totalHour = totalHour;
        this.remarks = remarks;
    }

    public LocalDate getDate() { return date; }
    public void setDate(LocalDate date) { this.date = date; }

    public String getStart() { return start; }
    public void setStart(String start) { this.start = start; }

    public String getEnd() { return end; }
    public void setEnd(String end) { this.end = end; }

    public String getTotalHour() { return totalHour; }
    public void setTotalHour(String totalHour) { this.totalHour = totalHour; }

    public String getRemarks() { return remarks; }
    public void setRemarks(String remarks) { this.remarks = remarks; }
}