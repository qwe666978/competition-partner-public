package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.dto.CaptainTransferDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.user.service.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class CaptainTransferAcceptanceService {
 private final AccountService accounts;
 private final UserBlockService blocks;
 private final TeamCompetitionAccess competitions;
 private final CaptainTransferMapper transfers;
 private final TeamApplicationMapper contexts;
 private final TeamMembershipMapper members;
 private final TeamMapper teams;
 private final RecruitmentSubmissionMapper submissions;
 private final NotificationService notifications;
 private final Clock clock;
 private final ObjectMapper json=new ObjectMapper();
 public CaptainTransferAcceptanceService(AccountService accounts,UserBlockService blocks,TeamCompetitionAccess competitions,
  CaptainTransferMapper transfers,TeamApplicationMapper contexts,TeamMembershipMapper members,TeamMapper teams,
  RecruitmentSubmissionMapper submissions,NotificationService notifications,Clock clock) {
  this.accounts=accounts;this.blocks=blocks;this.competitions=competitions;this.transfers=transfers;this.contexts=contexts;
  this.members=members;this.teams=teams;this.submissions=submissions;this.notifications=notifications;this.clock=clock;
 }

 @Transactional(isolation=Isolation.READ_COMMITTED)
 public AcceptedReceipt accept(long actor,long id,String key,Accept input) {
  accounts.me(actor);
  var known=transfers.own(actor,id);
  if(known==null || known.toUserId!=actor)throw missing();
  competitions.lock(known.scopeId);
  var pair=blocks.lockPair(actor,known.fromUserId);
  var team=contexts.lockContext(known.teamId);
  var first=members.lockTarget(known.teamId,Math.min(known.fromMembershipId,known.toMembershipId));
  var second=members.lockTarget(known.teamId,Math.max(known.fromMembershipId,known.toMembershipId));
  var row=transfers.lock(id);
  if(team==null || row==null || first==null || second==null)throw missing();
  if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
  var body=new Accept(input.expectedVersion(),input.expectedTeamVersion(),input.reason().strip(),input.confirmed());
  String digest=hash(body);
  var old=teams.replay(actor,"CAPTAIN_TRANSFER_ACCEPT",id,key);
  if(old!=null) {
   if(!old.requestHash.equals(digest))throw conflict("IDEMPOTENCY_CONFLICT","同键不能用于不同请求");
   return json.readValue(old.responseJson,AcceptedReceipt.class);
  }
  if(!"PENDING".equals(row.state) || row.version!=body.expectedVersion())throw conflict("TRANSFER_CHANGED","转让状态或版本已变化");
  var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
  if(!now.isBefore(row.expiresAt))throw conflict("TRANSFER_EXPIRED","转让已到期，不能接受");
  if(!Boolean.TRUE.equals(body.confirmed()) || body.reason().isBlank())throw invalid();
  if(!"ACTIVE".equals(team.lifecycle()) || team.captainId()!=row.fromUserId || team.version()!=body.expectedTeamVersion()
    || first.leftAt!=null || second.leftAt!=null || transfers.valid(row)!=1)
   throw conflict("TRANSFER_CONTEXT_CHANGED","队长、成员关系或团队版本已变化");
  blocks.requireNewInteraction(pair);
  var original=teams.own(row.fromUserId,row.teamId);
  Long pending=submissions.pending(row.teamId);
  if(transfers.changeCaptain(row.teamId,row.fromUserId,row.toUserId,team.version())!=1)
   throw conflict("TRANSFER_CONTEXT_CHANGED","当前队长已变化");
  if(pending!=null) {
   var submission=submissions.read(row.teamId,pending);
   if(submissions.close(row.teamId,pending,"CANCELLED",actor,"队长转让取消待审招募，需新队长核对重提",now)!=1)
    throw conflict("TRANSFER_CONTEXT_CHANGED","待审招募已变化");
   if(submission.claimedBy!=null)notifications.publishTransferSubmissionCancellation(submission.claimedBy,row.scopeId,submission.competitionRevisionId,pending);
   if(submission.submittedBy!=row.fromUserId && submission.submittedBy!=row.toUserId)
    notifications.publishTransferSubmissionCancellation(submission.submittedBy,row.scopeId,submission.competitionRevisionId,pending);
  }
  if(transfers.accept(id,actor,body.reason(),team.version()+1,now)!=1)throw conflict("TRANSFER_CHANGED","转让状态已变化");
  transfers.event(id,2,actor,"ACCEPTED",body.reason(),now);
  teams.event(row.teamId,actor,"CAPTAIN_CHANGED",team.version()+1,body.reason());
  notifications.publishCaptainTransfer(row.fromUserId,row.scopeId,original.creationRevisionId,id,"ACCEPTED");
  notifications.publishCaptainTransfer(row.toUserId,row.scopeId,original.creationRevisionId,id,"ACCEPTED");
  var result=new AcceptedReceipt(Long.toString(id),Long.toString(row.teamId),2,"ACCEPTED",team.version()+1);
  teams.remember(actor,"CAPTAIN_TRANSFER_ACCEPT",id,key,digest,json.writeValueAsString(result));
  return result;
 }
 private String hash(Object body){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
 private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到本人可接受的转让");}
 private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供合法参数、说明、明确确认及操作标识");}
 private static ApiException conflict(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);}
}
