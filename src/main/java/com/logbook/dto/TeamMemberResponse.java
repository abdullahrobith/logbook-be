package com.logbook.dto;

import java.time.LocalDate;

/**
 * Ringkasan satu anggota tim untuk halaman Tim atasan/admin.
 *
 * <p>Status dan total jam hanya mewakili Daily Log pada tanggal yang diminta
 * (default hari ini). Bila anggota belum memiliki Daily Log pada tanggal itu,
 * statusnya BELUM_MULAI dan totalnya 0. pendingDays menghitung seluruh Daily
 * Log berstatus MENUNGGU milik anggota.</p>
 */
public record TeamMemberResponse(
        Long userId,
        String fullName,
        String email,
        String jenis,
        LocalDate date,
        Long dailyLogId,
        String status,
        Integer totalDurationMinutes,
        long pendingDays
) {
}
