package com.competitionpartner.modules.team.domain;

import java.time.Instant;

/** Explicit public content projection; submissionId is internal and never serialized. */
public class PublicRecruitmentRow {
    public long id,scopeId,competitionRevisionId,submissionId,recruitmentVersion;
    public String name,goal,cooperationMode,cityText,captainPositionCode;
    public int capacity,memberCount;
    public Instant recruitmentDeadline,approvedAt;
}
