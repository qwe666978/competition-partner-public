package com.competitionpartner.modules.team.domain;

import java.time.Instant;

/** Internal projection; public responses deliberately omit private profile and exit details. */
public class TeamMembershipRow {
    public long id, teamId, scopeId, userId, captainId, teamVersion, creationRevisionId;
    public Long positionId;
    public String roleSnapshot, nickname, lifecycle, endAction, endReason;
    public Instant joinedAt, leftAt;
}
