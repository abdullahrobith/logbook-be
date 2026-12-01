package com.logbook.project;

/** Talent yang dapat menerima proyek, sesuai cakupan peran pengguna aktif. */
public record ManagedTalentResponse(
        Long userId,
        String fullName,
        String email,
        String jenis
) {}
