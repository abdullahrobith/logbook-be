package com.logbook.dto;

import java.time.LocalDate;
import java.util.List;

public class TimesheetExportDTO {
    private String consultantName;
    private String positionClient;
    private String periodText;
    private List<TimesheetDayDTO> days;
    private TimesheetSummaryDTO summary;
    private String talentName;
    private String approverName;
    private LocalDate exportDate;

    public TimesheetExportDTO() {}

    public String getConsultantName() { return consultantName; }
    public void setConsultantName(String consultantName) { this.consultantName = consultantName; }

    public String getPositionClient() { return positionClient; }
    public void setPositionClient(String positionClient) { this.positionClient = positionClient; }

    public String getPeriodText() { return periodText; }
    public void setPeriodText(String periodText) { this.periodText = periodText; }

    public List<TimesheetDayDTO> getDays() { return days; }
    public void setDays(List<TimesheetDayDTO> days) { this.days = days; }

    public TimesheetSummaryDTO getSummary() { return summary; }
    public void setSummary(TimesheetSummaryDTO summary) { this.summary = summary; }

    public String getTalentName() { return talentName; }
    public void setTalentName(String talentName) { this.talentName = talentName; }

    public String getApproverName() { return approverName; }
    public void setApproverName(String approverName) { this.approverName = approverName; }

    public LocalDate getExportDate() { return exportDate; }
    public void setExportDate(LocalDate exportDate) { this.exportDate = exportDate; }
}