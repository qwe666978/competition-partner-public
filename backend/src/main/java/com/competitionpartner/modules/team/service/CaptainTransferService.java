package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import com.competitionpartner.modules.notification.service.NotificationService;
import com.competitionpartner.modules.team.domain.CaptainTransferRow;
import com.competitionpartner.modules.team.dto.CaptainTransferDtos.*;
import com.competitionpartner.modules.team.mapper.*;
import com.competitionpartner.modules.user.service.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

/** Intent creation and negative closure; acceptance is handled in its own transaction service. */
@Service
public class CaptainTransferService {
 private final AccountService accounts; private final UserBlockService blocks; private final TeamCompetitionAccess competitions;
 private final TeamMapper teams; private final TeamMembershipMapper members; private final TeamApplicationMapper context;
 private final CaptainTransferMapper transfers; private final NotificationService notifications; private final Clock clock;
 private final ObjectMapper json=new ObjectMapper();
 public CaptainTransferService(AccountService accounts,UserBlockService blocks,TeamCompetitionAccess competitions,
  TeamMapper teams,TeamMembershipMapper members,TeamApplicationMapper context,CaptainTransferMapper transfers,NotificationService notifications,Clock clock) {
  this.accounts=accounts;this.blocks=blocks;this.competitions=competitions;this.teams=teams;this.members=members;
  this.context=context;this.transfers=transfers;this.notifications=notifications;this.clock=clock;
 }
 @Transactional(readOnly=true) public Item detail(long actor,long id){accounts.me(actor);return view(own(actor,id));}
 @Transactional(readOnly=true) public Page list(long actor,int page,int size){accounts.me(actor);if(page<1 || size<1 || size>50)throw invalid();return new Page(transfers.list(actor,size,((long)page-1)*size).stream().map(this::view).toList(),page,size,transfers.count(actor));}

 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Receipt create(long actor,long teamId,String key,Create input) {
  accounts.me(actor);var target=members.captainTarget(actor,teamId,input.targetMembershipId());if(target==null)throw missing();
  if(target.userId==actor)throw conflict("INVALID_TRANSFER_TARGET","只能转让给当前普通成员");
  competitions.lock(target.scopeId);var pair=blocks.lockPair(actor,target.userId);var team=context.lockContext(teamId);
  if(team==null || team.captainId()!=actor)throw missing();
  var body=new Create(input.expectedTeamVersion(),input.targetMembershipId(),input.message().strip());
  var replay=replay(actor,"CAPTAIN_TRANSFER_CREATE",teamId,key,body);if(replay!=null)return replay;
  var from=members.viewer(actor,teamId);var recipient=members.lockTarget(teamId,input.targetMembershipId());
  if(!"ACTIVE".equals(team.lifecycle()) || team.version()!=body.expectedTeamVersion() || from==null || recipient==null || recipient.leftAt!=null)throw conflict("TRANSFER_CONTEXT_CHANGED","团队版本或当前成员关系已变化");
  if(body.message().isBlank())throw invalid();blocks.requireNewInteraction(pair);
  var pending=transfers.pending(teamId);var now=now();
  if(pending!=null) {
   String ended=transfers.valid(pending)==0?"INVALIDATED":!now.isBefore(pending.expiresAt)?"EXPIRED":null;
   if(ended==null)throw conflict("TRANSFER_PENDING","本队已有待处理转让");
   finish(pending,actor,ended,"原转让已到期或成员上下文失效",now);
  }
  var row=new CaptainTransferRow();row.teamId=teamId;row.scopeId=target.scopeId;row.fromUserId=actor;row.toUserId=target.userId;
  row.fromMembershipId=from.id;row.toMembershipId=recipient.id;row.teamVersion=team.version();row.message=body.message();row.createdAt=now;row.expiresAt=now.plus(Duration.ofHours(24));
  transfers.create(row);transfers.event(row.id,1,actor,"CREATED",null,now);publish(row,"PENDING");
  var result=new Receipt(row.id.toString(),Long.toString(teamId),1,"PENDING");remember(actor,"CAPTAIN_TRANSFER_CREATE",teamId,key,body,result);return result;
 }

 @Transactional(isolation=Isolation.READ_COMMITTED)
 public Receipt close(long actor,long id,String key,Close input,boolean withdraw) {
  accounts.me(actor);var known=own(actor,id);
  if((withdraw?known.fromUserId:known.toUserId)!=actor)throw missing();
  competitions.lock(known.scopeId);blocks.lockPair(actor,actor==known.fromUserId?known.toUserId:known.fromUserId);
  context.lockContext(known.teamId);var row=transfers.lock(id);
  var body=new Close(input.expectedVersion(),input.reason().strip());String operation=withdraw?"CAPTAIN_TRANSFER_WITHDRAW":"CAPTAIN_TRANSFER_REJECT";
  var replay=replay(actor,operation,id,key,body);if(replay!=null)return replay;
  if(!"PENDING".equals(row.state) || row.version!=body.expectedVersion())throw conflict("TRANSFER_CHANGED","转让状态或版本已变化");
  if(body.reason().isBlank())throw invalid();String state=withdraw?"WITHDRAWN":"REJECTED";
  finish(row,actor,state,body.reason(),now());var result=new Receipt(Long.toString(id),Long.toString(row.teamId),2,state);
  remember(actor,operation,id,key,body,result);return result;
 }
 private void finish(CaptainTransferRow row,long actor,String state,String reason,Instant now) {
  if(transfers.close(row.id,state,actor,reason,now)!=1)throw conflict("TRANSFER_CHANGED","转让状态已变化");
  transfers.event(row.id,2,actor,state,reason,now);publish(row,state);
 }
 private void publish(CaptainTransferRow row,String state){var team=teams.own(context.context(row.teamId).captainId(),row.teamId);notifications.publishCaptainTransfer(row.fromUserId,row.scopeId,team.creationRevisionId,row.id,state);notifications.publishCaptainTransfer(row.toUserId,row.scopeId,team.creationRevisionId,row.id,state);}
 private Item view(CaptainTransferRow r){return new Item(r.id.toString(),Long.toString(r.teamId),Long.toString(r.fromUserId),Long.toString(r.toUserId),Long.toString(r.fromMembershipId),Long.toString(r.toMembershipId),r.state,r.version,r.message,r.createdAt,r.expiresAt,!clock.instant().isBefore(r.expiresAt),transfers.valid(r)>0,r.closedAt,r.closeReason);}
 private CaptainTransferRow own(long actor,long id){var r=transfers.own(actor,id);if(r==null)throw missing();return r;}
 private Receipt replay(long actor,String op,long target,String key,Object body){if(key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();var old=teams.replay(actor,op,target,key);if(old==null)return null;if(!old.requestHash.equals(hash(body)))throw conflict("IDEMPOTENCY_CONFLICT","同键不能用于不同请求");return json.readValue(old.responseJson,Receipt.class);}
 private void remember(long actor,String op,long target,String key,Object body,Receipt receipt){teams.remember(actor,op,target,key,hash(body),json.writeValueAsString(receipt));}
 private String hash(Object body){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
 private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
 private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问的转让或本队成员");}
 private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请提供合法参数、说明及操作标识");}
 private static ApiException conflict(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);}
}
