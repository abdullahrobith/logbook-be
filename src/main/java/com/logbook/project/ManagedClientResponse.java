package com.logbook.project;

/** Client aktif yang dapat dipilih saat membuat proyek baru. */
public record ManagedClientResponse(
        Long clientId,
        String clientName,
        String color
) {}
