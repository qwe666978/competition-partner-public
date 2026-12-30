package com.competitionpartner.modules.team.domain;

import java.time.Instant;
public class TeamRow {
    public Long id; public long scopeId,captainId,creationRevisionId,version;
    public Long workingRevisionId;
    public long sourceRevisionId(){return workingRevisionId==null?creationRevisionId:workingRevisionId;}
    public String categoryCode,name,goal,reviewStatus,lifecycle,endReason,recruitmentStatus;
    public int capacity,memberCount; public Instant recruitmentDeadline,createdAt,endedAt;
}
