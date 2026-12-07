package com.logbook.dto;

import java.util.List;

public record SupervisorTeamResponse(
        Long supervisorId,
        String supervisorName,
        String supervisorEmail,
        String supervisorJenis,
        long teamSize,
        List<TeamMemberResponse> members
) {
}
