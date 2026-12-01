package com.logbook.service;

import com.logbook.dto.TimesheetDayDTO;
import com.logbook.dto.TimesheetExportDTO;
import com.logbook.dto.TimesheetSummaryDTO;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.util.List;

@Service
public class TimesheetExcelService {

    private final TimesheetQueryService queryService;

    public TimesheetExcelService(TimesheetQueryService queryService) {
        this.queryService = queryService;
    }

    public byte[] generateExcel(Object currentUser, LocalDate periodStart,
                                LocalDate periodEnd, Long talentId) throws IOException {

        List<TimesheetExportDTO> dataList = queryService.getDataForExport(currentUser, periodStart, periodEnd, talentId);

        try (XSSFWorkbook wb = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {

            for (TimesheetExportDTO data : dataList) {
                XSSFSheet sheet = wb.createSheet(safeSheetName(data.getTalentName()));
                buildSheet(wb, sheet, data);
            }

            wb.write(out);
            return out.toByteArray();
        }
    }

    private void buildSheet(XSSFWorkbook wb, XSSFSheet sheet, TimesheetExportDTO data) {
        // Lebar Kolom
        sheet.setColumnWidth(0, 14 * 256); // Date
        sheet.setColumnWidth(1, 10 * 256); // Start
        sheet.setColumnWidth(2, 10 * 256); // End
        sheet.setColumnWidth(3, 12 * 256); // Total Hour
        sheet.setColumnWidth(4, 50 * 256); // Remarks
        sheet.setColumnWidth(5, 10 * 256);

        // Siapkan Style
        CellStyle titleStyle = createTitleStyle(wb);
        CellStyle labelStyle = createLabelStyle(wb);
        CellStyle headerStyle = createHeaderStyle(wb);
        CellStyle wrapStyle = createBodyStyle(wb, true);
        CellStyle centerStyle = createBodyStyle(wb, false);

        int rowIdx = 0;

        // 1. Judul
        Row titleRow = sheet.createRow(rowIdx++);
        titleRow.setHeight((short) 600);
        Cell title = titleRow.createCell(0);
        title.setCellValue("Consultant Timesheet");
        title.setCellStyle(titleStyle);
        sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, 5));

        // 2. Info Header
        rowIdx = writeInfoRow(sheet, rowIdx, "Consultant Name", data.getConsultantName(), labelStyle, centerStyle);
        rowIdx = writeInfoRow(sheet, rowIdx, "Position - Client", data.getPositionClient(), labelStyle, centerStyle);
        rowIdx = writeInfoRow(sheet, rowIdx, "Period", data.getPeriodText(), labelStyle, centerStyle);

        // 3. Header Tabel (2 Baris)
        Row h1 = sheet.createRow(rowIdx++);
        Row h2 = sheet.createRow(rowIdx++);
        h1.setHeight((short) 500);
        h2.setHeight((short) 500);

        createCell(h1, 0, "Date", headerStyle);
        createCell(h1, 1, "Working Hour", headerStyle);
        createCell(h1, 3, "Total\nHour", headerStyle);
        createCell(h1, 4, "Remarks", headerStyle);
        
        createCell(h2, 1, "Start", headerStyle);
        createCell(h2, 2, "End", headerStyle);

        int hRow1 = h1.getRowNum();
        int hRow2 = h2.getRowNum();
        sheet.addMergedRegion(new CellRangeAddress(hRow1, hRow2, 0, 0)); // Date
        sheet.addMergedRegion(new CellRangeAddress(hRow1, hRow1, 1, 2)); // Working Hour
        sheet.addMergedRegion(new CellRangeAddress(hRow1, hRow2, 3, 3)); // Total Hour
        sheet.addMergedRegion(new CellRangeAddress(hRow1, hRow2, 4, 5)); // Remarks

        // 4. Isi Data Harian
        if (data.getDays() != null) {
            for (TimesheetDayDTO day : data.getDays()) {
                Row r = sheet.createRow(rowIdx++);
                r.setHeight((short) 600); // Tinggi baris agar teks panjang kelihatan

                createCell(r, 0, day.getDate() != null ? day.getDate().toString() : "", centerStyle);
                createCell(r, 1, day.getStart() != null && !day.getStart().isEmpty() ? day.getStart() : "-", centerStyle);
                createCell(r, 2, day.getEnd() != null && !day.getEnd().isEmpty() ? day.getEnd() : "-", centerStyle);
                createCell(r, 3, day.getTotalHour() != null ? day.getTotalHour() : "", centerStyle);
                createCell(r, 4, day.getRemarks() != null ? day.getRemarks() : "", wrapStyle);
                createCell(r, 5, "", wrapStyle);

                int rowNum = r.getRowNum();
                sheet.addMergedRegion(new CellRangeAddress(rowNum, rowNum, 4, 5));
            }
        }

        // 5. Summary
        rowIdx += 1;
        TimesheetSummaryDTO s = data.getSummary();
        if (s != null) {
            rowIdx = writeSummaryLine(sheet, rowIdx, "a. Jumlah hari kerja", s.getWorkDays(), centerStyle);
            rowIdx = writeSummaryLine(sheet, rowIdx, "b. Jumlah hari libur", s.getHolidays(), centerStyle);
            rowIdx = writeSummaryLine(sheet, rowIdx, "c. Jumlah hari pegawai sakit", s.getSickDays(), centerStyle);
            rowIdx = writeSummaryLine(sheet, rowIdx, "d. Jumlah hari pegawai cuti", s.getLeaveDays(), centerStyle);
            rowIdx = writeSummaryLine(sheet, rowIdx, "e. Jumlah hari pegawai alfa", s.getAbsentDays(), centerStyle);
            rowIdx = writeSummaryLine(sheet, rowIdx, "f. Jumlah kehadiran pegawai", s.getAttendanceDays(), centerStyle);
            rowIdx = writeSummaryLine(sheet, rowIdx, "f. Presentase kehadiran pegawai (f/a)", s.getAttendancePercent() + "%", centerStyle);
        }

        // 6. Tanda Tangan
        rowIdx += 2;
        Row signLabel = sheet.createRow(rowIdx++);
        createCell(signLabel, 0, "Date", labelStyle);
        createCell(signLabel, 2, "Tanda Tangan Pegawai", labelStyle);
        createCell(signLabel, 4, "Disetujui Oleh", labelStyle);

        int sRow = signLabel.getRowNum();
        sheet.addMergedRegion(new CellRangeAddress(sRow, sRow, 0, 1));
        sheet.addMergedRegion(new CellRangeAddress(sRow, sRow, 2, 3));
        sheet.addMergedRegion(new CellRangeAddress(sRow, sRow, 4, 5));

        Row signValue = sheet.createRow(rowIdx);
        signValue.setHeight((short) 1500); // Ruang untuk TTD
        createCell(signValue, 0, data.getExportDate() != null ? data.getExportDate().toString() : "", centerStyle);
        createCell(signValue, 2, "[" + (data.getTalentName() != null ? data.getTalentName() : "") + "]", centerStyle);
        createCell(signValue, 4, "[" + (data.getApproverName() != null ? data.getApproverName() : "") + "]", centerStyle);

        int vRow = signValue.getRowNum();
        sheet.addMergedRegion(new CellRangeAddress(vRow, vRow, 0, 1));
        sheet.addMergedRegion(new CellRangeAddress(vRow, vRow, 2, 3));
        sheet.addMergedRegion(new CellRangeAddress(vRow, vRow, 4, 5));
    }

    // ================= HELPER METHODS =================

    private int writeInfoRow(XSSFSheet sheet, int rowIdx, String label, String value, CellStyle labelStyle, CellStyle valueStyle) {
        Row row = sheet.createRow(rowIdx);
        row.setHeight((short) 400);
        createCell(row, 0, label, labelStyle);
        createCell(row, 1, value != null ? value : "", valueStyle);
        for (int c = 2; c <= 5; c++) createCell(row, c, "", valueStyle);
        int rn = row.getRowNum();
        sheet.addMergedRegion(new CellRangeAddress(rn, rn, 1, 5));
        return rowIdx + 1;
    }

    private int writeSummaryLine(XSSFSheet sheet, int rowIdx, String label, Object value, CellStyle valueStyle) {
        Row row = sheet.createRow(rowIdx);
        createCell(row, 0, label, null);
        createCell(row, 1, String.valueOf(value), valueStyle);
        return rowIdx + 1;
    }

    private void createCell(Row row, int col, String value, CellStyle style) {
        Cell cell = row.createCell(col);
        cell.setCellValue(value);
        if (style != null) cell.setCellStyle(style);
    }

    private CellStyle createTitleStyle(XSSFWorkbook wb) {
        CellStyle s = wb.createCellStyle();
        Font f = wb.createFont();
        f.setBold(true);
        f.setFontHeightInPoints((short) 14);
        s.setFont(f);
        s.setAlignment(HorizontalAlignment.CENTER);
        s.setVerticalAlignment(VerticalAlignment.CENTER);
        applyThinBorder(s);
        return s;
    }

    private CellStyle createLabelStyle(XSSFWorkbook wb) {
        CellStyle s = wb.createCellStyle();
        Font f = wb.createFont();
        f.setBold(true);
        s.setFont(f);
        s.setVerticalAlignment(VerticalAlignment.CENTER);
        applyThinBorder(s);
        return s;
    }

    private CellStyle createHeaderStyle(XSSFWorkbook wb) {
        CellStyle s = wb.createCellStyle();
        Font f = wb.createFont();
        f.setBold(true);
        s.setFont(f);
        s.setAlignment(HorizontalAlignment.CENTER);
        s.setVerticalAlignment(VerticalAlignment.CENTER);
        s.setWrapText(true);
        s.setFillForegroundColor(IndexedColors.PALE_BLUE.getIndex());
        s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        applyThinBorder(s);
        return s;
    }

    private CellStyle createBodyStyle(XSSFWorkbook wb, boolean wrap) {
        CellStyle s = wb.createCellStyle();
        s.setVerticalAlignment(VerticalAlignment.TOP);
        s.setWrapText(wrap);
        applyThinBorder(s);
        return s;
    }

    private void applyThinBorder(CellStyle s) {
        s.setBorderTop(BorderStyle.THIN);
        s.setBorderBottom(BorderStyle.THIN);
        s.setBorderLeft(BorderStyle.THIN);
        s.setBorderRight(BorderStyle.THIN);
    }

    private String safeSheetName(String name) {
        if (name == null || name.isBlank()) return "Timesheet";
        String clean = name.replaceAll("[\\\\/?*\\[\\]:]", "_");
        return clean.length() > 31 ? clean.substring(0, 31) : clean;
    }
}