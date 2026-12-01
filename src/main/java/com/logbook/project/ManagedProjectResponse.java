package com.logbook.project;

import java.util.List;

/** Proyek aktif beserta talent yang sedang ditugaskan. */
public record ManagedProjectResponse(
        Long projectId,
        String projectName,
        String clientName,
        String color,
        List<ManagedTalentResponse> talents
) {}
