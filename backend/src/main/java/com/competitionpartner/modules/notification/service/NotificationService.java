package com.competitionpartner.modules.notification.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.notification.dto.NotificationDtos.*;
import com.competitionpartner.modules.notification.mapper.NotificationMapper;
import com.competitionpartner.modules.user.service.AccountService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class NotificationService {
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishRecheck(String appeal,long author,long owner) {
        if(owner==author||mapper.insertRecheck(owner,appeal)!=1||mapper.insertRecheck(author,appeal)!=1)
            throw new IllegalStateException("Missing notification source for review recheck");
    }
    /** New closures only. Both notices must commit with the original decision transaction. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishReviewAppealDecision(String appeal,long author,long owner) {
        if(appeal==null||!appeal.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
            ||author<1||owner<1||author==owner)
            throw new IllegalArgumentException("Invalid review appeal notification parties");
        if(mapper.insertReviewAppealDecision(owner,appeal,true)!=1
            ||mapper.insertReviewAppealDecision(author,appeal,false)!=1)
            throw new IllegalStateException("Review appeal notification party source missing");
    }
    /** Only a generic result notice; private content stays behind the owner's object authorization. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishEvidenceDecision(long recipient,String experience,long contentVersion,String request) {
        if(experience==null||request==null||!experience.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")
            ||!request.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")||contentVersion<1||contentVersion>9007199254740991L)
            throw new IllegalArgumentException("Invalid evidence notification reference");
        String target="/account/experiences/"+experience+"/revisions/"+contentVersion+"/evidence-reviews/"+request;
        mapper.insertEvidenceDecision(recipient,"evidence-decision:"+request,request,target);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishRecruitmentClosure(long recipient,long scope,long revision,long team,long version) {
        mapper.insert(recipient,"team-recruitment-close:"+team+":"+version,"TEAM_RECRUITMENT_CLOSED",scope,revision,
            "团队已关闭招募","团队 #"+team+" 已停止招募和新增入队，现有成员保留。待处理请求仍可撤回或拒绝；审核通过不会自动重开招募。不改变官方报名状态。","/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishDissolvedRequest(long recipient,long scope,long revision,long team,long request,boolean invitation,boolean captain) {
        String kind=invitation?"TEAM_INVITATION_INVALIDATED":"TEAM_APPLICATION_INVALIDATED";
        String event=(invitation?"team-invitation:":"team-application:")+request+":INVALIDATED";
        String target=invitation?"/account/team-invitations/"+request:
            captain?"/account/teams/"+team+"/applications/"+request:"/account/team-applications/"+request;
        mapper.insert(recipient,event,kind,scope,revision,"团队解散，组队请求已失效",
            "团队 #"+team+" 已解散，待处理请求 #"+request+" 不能再入队；记录保留，不改变官方报名状态。",target);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishTeamInvitation(long recipient,long scope,long revision,long invitation,String state) {
        String label=switch(state){case "PENDING"->"待受邀者回应";case "WITHDRAWN"->"已撤回";case "REJECTED"->"已拒绝";case "INVALIDATED"->"已失效";case "ACCEPTED"->"已接受并建立站内成员关系";default->throw new IllegalArgumentException("Unknown invitation state");};
        mapper.insert(recipient,"team-invitation:"+invitation+":"+state,"TEAM_INVITATION_"+state,scope,revision,
            "组队邀请状态更新","邀请 #"+invitation+"："+label+(state.equals("ACCEPTED")?"。不代表官方报名或参赛证明。":"。意向不占席位，不代表已入队或官方报名。"),"/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishCaptainTransfer(long recipient,long scope,long revision,long transfer,String state) {
        if(!java.util.Set.of("PENDING","WITHDRAWN","REJECTED","EXPIRED","INVALIDATED","ACCEPTED").contains(state))throw new IllegalArgumentException("Unknown transfer state");
        String label=switch(state){case "PENDING"->"待回应";case "WITHDRAWN"->"已撤回";case "REJECTED"->"已拒绝";case "EXPIRED"->"已到期";case "ACCEPTED"->"已接受，当前队长已更换";default->"已失效";};
        mapper.insert(recipient,"captain-transfer:"+transfer+":"+state,"CAPTAIN_TRANSFER_"+state,scope,revision,
            "队长转让状态更新","转让 #"+transfer+"："+label+(state.equals("ACCEPTED")?"。成员和岗位保留，公开招募已暂停，待审提交取消；新队长须核对后重新提交审核。":"。仅记录意向，不更换队长。"),"/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishTransferSubmissionCancellation(long recipient,long scope,long revision,long submission) {
        mapper.insert(recipient,"transfer-submission-cancelled:"+submission,"TEAM_RECRUITMENT_CANCELLED",scope,revision,
            "招募待审任务已取消","队长转让后原待审提交取消，历史保留，不能继续审核；需新队长核对重提。","/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishMemberRemoval(long recipient,long scope,long revision,long team,long membership,boolean captain) {
        mapper.insert(recipient,"team-member-removed:"+membership,"TEAM_MEMBER_REMOVED",scope,revision,
            captain?"成员移除已保存":"站内成员关系已被移除",
            "团队 #"+team+" 的一段成员关系已结束，席位释放，历史保留。本人可在我的成员关系查看原因；不改变官方报名状态。","/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishMemberExit(long recipient,long scope,long revision,long team,long membership,boolean captain) {
        mapper.insert(recipient,"team-member-exit:"+membership,"TEAM_MEMBER_EXITED",scope,revision,
            captain?"团队成员已退出":"已退出站内团队",
            "团队 #"+team+" 的一段站内成员关系已结束，席位已释放，成员历史保留；不改变官方报名状态。","/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishTeamApplication(long recipient,long scope,long revision,long request,String state) {
        if(!java.util.Set.of("PENDING","WITHDRAWN").contains(state))throw new IllegalArgumentException("Unsupported application state");
        mapper.insert(recipient,"team-application:"+request+":"+state,"TEAM_APPLICATION_"+state,scope,revision,
            state.equals("PENDING")?"收到入队申请":"入队申请已撤回",
            "申请 #"+request+(state.equals("PENDING")?" 已提交待处理；不占席位，也不表示已经入队。":" 已由申请者撤回，历史保留。"),"/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishApplicationRejection(long recipient,long scope,long revision,long request) {
        mapper.insert(recipient,"team-application:"+request+":REJECTED","TEAM_APPLICATION_REJECTED",scope,revision,
            "入队申请未获接受","申请 #"+request+" 已由本队队长拒绝，原因请在本人记录查看；不代表官方资格裁定。","/account/team-applications/"+request);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishApplicationOutcome(long recipient,long scope,long revision,long team,long request,String state,boolean captain) {
        if(!java.util.Set.of("ACCEPTED","INVALIDATED").contains(state))throw new IllegalArgumentException("Unsupported join outcome");
        mapper.insert(recipient,"team-application:"+request+":"+state,"TEAM_APPLICATION_"+state,scope,revision,
            state.equals("ACCEPTED")?"站内入队已完成":"入队申请已失效",
            state.equals("ACCEPTED")?"申请已批准，站内成员关系已建立；不代表官方报名或参赛证明。":"本届次赛道已有有效团队关系，原申请已失效，历史保留。",
            captain?"/account/teams/"+team+"/applications/"+request:"/account/team-applications/"+request);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishRecruitmentApproval(long recipient,long scope,long revision,long team,long submission){
        mapper.insert(recipient,"recruitment-approval:"+submission,"TEAM_RECRUITMENT_APPROVED",scope,revision,"招募审核通过已保存",
            "本次提交已通过审核，已审内容按当前赛事、团队和招募条件公开；不代表官方报名或主办方资格确认。","/account/teams/"+team+"/submissions/"+submission);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishRecruitmentRejection(long recipient,long scope,long revision,long team,long submission) {
        mapper.insert(recipient,"recruitment-rejection:"+submission,"TEAM_RECRUITMENT_REJECTED",scope,revision,
            "招募审核未通过","招募提交 #"+submission+" 已驳回，原快照及理由保留。请核对理由后修改草稿并重新提交；招募仍未公开。",
            "/account/teams/"+team+"/submissions/"+submission);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishRecruitmentAssignment(long actor,long scope,long revision,long submission) {
        mapper.insert(actor,"recruitment-assignment:"+submission,"TEAM_RECRUITMENT_ASSIGNED",scope,revision,
            "已领取招募审核任务","招募提交 #"+submission+" 已分配给你。领取仅记录分工，不代表通过、公开或官方资格核验。","/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishTeamSubmission(long actor,long scope,long revision,long team,long submission,String state){
        String body=switch(state){case "PENDING"->"已保存不可变快照，草稿编辑已冻结；提交不等于审核通过或公开。";case "WITHDRAWN"->"已撤回待处理提交，原快照保留，可继续编辑草稿。";case "CANCELLED"->"团队解散，待处理招募提交已取消，原快照保留。";default->throw new IllegalArgumentException("Unknown submission state");};
        mapper.insert(actor,"team-submission:"+submission+":"+state,"TEAM_RECRUITMENT_"+state,scope,revision,"招募提交状态更新",body,"/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishTeamDraft(long actor,long scope,long revision,long team,long version){
        mapper.insert(actor,"team-draft:"+team+":"+version,"TEAM_DRAFT_SAVED",scope,revision,"私有招募草稿已保存","团队 #"+team+" 的岗位草稿仍未公开，不代表已提交审核或完成官方报名。","/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishTeam(long actor,long scope,long revision,long team,long version,boolean dissolved) {
        mapper.insert(actor,"team:"+team+":"+version,dissolved?"TEAM_DISSOLVED":"TEAM_CREATED",scope,revision,
            dissolved?"团队已解散":"私有团队已创建",dissolved?"团队 #"+team+" 已释放有效成员资格，成员历史保留。":"团队 #"+team+" 的队长已计入人数。招募草稿未公开，站内团队不代表官方报名。","/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishTeamCompletion(long recipient,long scope,long revision,long team,long version) {
        mapper.insert(recipient,"team:"+team+":"+version,"TEAM_COMPLETED",scope,revision,
            "队长已标记站内合作完成","团队 #"+team+" 的有效成员关系已结束、资格已释放，历史保留。此标记不是官方参赛或获奖证明，不自动取得评价资格。","/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishCompletionSubmissionCancellation(long recipient,long scope,long revision,long submission) {
        mapper.insert(recipient,"team-submission:"+submission+":CANCELLED","TEAM_RECRUITMENT_CANCELLED",scope,revision,
            "招募提交状态更新","队长标记站内合作完成，待处理招募提交已取消，原快照保留。","/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishCompletedRequest(long recipient,long scope,long revision,long team,long request,boolean invitation,boolean captain) {
        String kind=invitation?"TEAM_INVITATION_INVALIDATED":"TEAM_APPLICATION_INVALIDATED";
        String event=(invitation?"team-invitation:":"team-application:")+request+":INVALIDATED";
        String target=invitation?"/account/team-invitations/"+request:
            captain?"/account/teams/"+team+"/applications/"+request:"/account/team-applications/"+request;
        mapper.insert(recipient,event,kind,scope,revision,"站内合作已结束，组队请求已失效",
            "团队 #"+team+" 已由队长标记站内合作完成，待处理请求 #"+request+" 不能再入队；记录保留，不改变官方报名状态。",target);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishRecruitmentRevision(long actor,long scope,long revision,long team,long version) {
        mapper.insert(actor,"team-recruitment-revise:"+team+":"+version,"TEAM_RECRUITMENT_REVISION",scope,revision,
            "私有招募修订已开启","原已审招募仍按实时条件展示；提交复审时暂停，撤回或驳回不恢复，通过后才可恢复。成员与历史保留，已关闭招募不会自动重开。","/notifications");
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishTeamSourceMigration(long recipient,long scope,long revision,long team,long version) {
        mapper.insert(recipient,"team-source:"+team+":"+version,"TEAM_SOURCE_MIGRATED",scope,revision,
            "团队已确认新的赛事来源","团队 #"+team+" 的成员与岗位保留；旧申请和邀请不换绑，招募仍需重新审核，已关闭招募不会自动重开。来源更新不代表官方资格或报名成功。","/notifications");
    }
    private final NotificationMapper mapper;
    private final AccountService accounts;
    public NotificationService(NotificationMapper mapper,AccountService accounts) { this.mapper=mapper; this.accounts=accounts; }
    /** Must participate in the caller's business transaction; there is no asynchronous fake delivery. */
    @Transactional(propagation=Propagation.MANDATORY)
    public void publish(long recipientId,long scopeId,long revisionId,String kind) {
        String title=switch(kind) {
            case "SUBMITTED" -> "赛事已提交审核";
            case "WITHDRAWN" -> "赛事审核已撤回";
            case "APPROVED" -> "赛事审核通过";
            case "REJECTED" -> "赛事审核未通过";
            case "ASSIGNED" -> "已领取赛事审核任务";
            default -> throw new IllegalArgumentException("Unsupported notification kind");
        };
        String body=switch(kind) {
            case "SUBMITTED" -> "提交不等于公开。请在赛事草稿查看状态。";
            case "WITHDRAWN" -> "本次提交已撤回。需修改时请创建新修订。";
            case "APPROVED" -> "本版本已通过平台审核，可在竞赛广场查看；不代表主办方认证或报名成功。";
            case "REJECTED" -> "请在赛事草稿查看审核理由，再创建新修订。";
            default -> "请在审核工作台查看已领取的具体版本。";
        };
        String target="ASSIGNED".equals(kind)?"/admin/competition-submissions/"+revisionId:"/account/competition-drafts/"+scopeId;
        mapper.insert(recipientId,"competition:"+revisionId+":"+kind,kind,scopeId,revisionId,title,body,target);
    }
    // 顶栏只需要数字，不能为刷新角标把通知正文加载到其他页面。
    @Transactional(readOnly=true)
    public long unreadCount(long recipient) {
        accounts.me(recipient);
        return mapper.unread(recipient);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(long recipient,int page,int size,boolean unreadOnly) {
        accounts.me(recipient); validatePage(page,size);
        var rows=mapper.list(recipient,size,((long)page-1)*size,unreadOnly);
        var items=rows.stream().map(r -> new Item(r.id.toString(),r.kind,r.title,r.body,r.targetPath,r.readAt,r.createdAt)).toList();
        long unread=mapper.unread(recipient);
        return new Page(items,page,size,unreadOnly ? unread : mapper.count(recipient),unread);
    }

    // 确认时沿用本人列表顶部的编号，不能按点击确认时的最新编号扩大范围。
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public int readThrough(long recipient,long upper) {
        accounts.me(recipient);
        if (mapper.own(recipient,upper)==null)
            throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到该通知");
        return mapper.markThrough(recipient,upper);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishPublication(long recipient,long scope,long revision,long version,boolean archive,String reason) {
        String kind=archive?"COMPETITION_ARCHIVED":"COMPETITION_RELEASED";
        String title=archive?"赛事已归档":"赛事已解除归档，仍需复审";
        String body=(archive?"赛事已停止公开，待审任务已结束；可准备新修订，但归档期间不能提交。":"解除归档不直接恢复公开，请重新提交最新内容并等待审核。")+"处理说明："+reason;
        mapper.insert(recipient,"publication:"+scope+":"+version,kind,scope,revision,title,body,"/account/competition-drafts/"+scope);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishArchiveAppealResult(long recipient,long scope,long revision,long appeal,String state,String reason) {
        String outcome=switch(state){case "SUPPORTED" -> "申诉获支持，已解除归档但仍暂停公开，需重新提交内容审核。";case "REJECTED" -> "申诉本次不获支持，赛事仍归档；补充说明后可再提交。";case "CLOSED_CHANGED" -> "原归档已变化，本次申诉结束处理，不判定原申诉对错。";default -> throw new IllegalArgumentException("Unsupported appeal decision");};
        mapper.insert(recipient,"archive-appeal:"+appeal+":decided","ARCHIVE_APPEAL_DECIDED",scope,revision,"归档申诉处理结果",outcome+"处理说明："+reason,"/account/competition-drafts/"+scope);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishArchiveAppeal(long recipient,long scope,long revision,long appeal) {
        mapper.insert(recipient,"archive-appeal:"+appeal+":submitted","ARCHIVE_APPEAL_SUBMITTED",scope,revision,"归档申诉已提交","申诉已记录，提交不恢复公开。请在本人草稿查看独立复核结果；支持申诉后仍须重新提交内容审核。","/account/competition-drafts/"+scope);
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void publishLead(long recipient,long lead,String outcome) {
        String body="RESOLVED".equals(outcome)?"线索已关联到已审核赛事，请查看处理说明。平台审核不代表官方认证或报名成功。":"线索本次未采纳，请在本人线索中查看原因。";
        mapper.insertLead(recipient,"lead:"+lead+":"+outcome,lead,body,"/account/competition-leads/"+lead);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public ReadResult read(long recipient,long id) {
        accounts.me(recipient);
        if (mapper.own(recipient,id)==null) throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到该通知");
        mapper.markRead(recipient,id);
        var row=mapper.own(recipient,id);
        return new ReadResult(row.id.toString(),row.readAt);
    }
    private static void validatePage(int page,int size) {
        if (page<1 || size<1 || size>50) throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","页码须从1开始，每页1至50条");
    }
}
