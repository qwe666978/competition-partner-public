package com.competitionpartner.modules.team.domain;
import java.time.Instant;
public class CaptainTransferRow {
 public Long id;
 public long teamId,scopeId,fromUserId,toUserId,fromMembershipId,toMembershipId,teamVersion,version;
 public String state,message,closeReason;
 public Instant createdAt,expiresAt,closedAt;
}
