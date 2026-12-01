package com.logbook.project;

import java.util.List;

/**
 * Payload pembuatan proyek baru beserta talent yang receiving assignment.
 */
public record CreateProjectRequest(
        String name,
        String clientName,
        String color,
        List<Long> talentIds
) {}
