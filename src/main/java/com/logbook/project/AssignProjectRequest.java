package com.logbook.project;

import java.util.List;

/** Payload penugasan proyek yang sudah ada ke satu atau beberapa talent. */
public record AssignProjectRequest(List<Long> talentIds) {}
