package com.competitionpartner.modules.team.domain;

/** Read-only groups; OVERDUE does not change a persisted request state. */
public enum TeamRequestStatusFilter {
    ALL, PENDING, OVERDUE, CLOSED
}
