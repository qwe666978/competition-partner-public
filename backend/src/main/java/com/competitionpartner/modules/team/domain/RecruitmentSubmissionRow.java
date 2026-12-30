package com.competitionpartner.modules.team.domain;
import java.time.Instant;
public class RecruitmentSubmissionRow {
 public Long id; public long teamId,scopeId,competitionRevisionId,submittedVersion,submittedBy;
 public String state,name,goal,cooperationMode,cityText,captainPositionCode,closeReason;
 public int capacity; public Instant recruitmentDeadline,createdAt,closedAt;
 public long reviewVersion; public Long claimedBy; public Instant claimedAt;
}
