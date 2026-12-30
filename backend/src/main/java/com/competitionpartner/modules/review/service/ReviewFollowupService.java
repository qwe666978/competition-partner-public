package com.competitionpartner.modules.review.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.review.dto.ReviewFollowupDtos.*;
import com.competitionpartner.modules.review.mapper.*;
import java.security.*;
import java.time.Clock;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class ReviewFollowupService {
    private final ReviewAppealAccessService access;
    private final ReviewAppealAccessMapper appeals;
    private final ReviewAppealDecisionMapper originals;
    private final ReviewStorageMapper scores;
    private final ReviewFollowupMapper data;
    private final Clock clock;
    private final boolean enabled;
    private final com.competitionpartner.modules.notification.service.NotificationService notices;
    private final ObjectMapper json=new ObjectMapper();
    public ReviewFollowupService(ReviewAppealAccessService access,ReviewAppealAccessMapper appeals,
          ReviewAppealDecisionMapper originals,ReviewStorageMapper scores,ReviewFollowupMapper data,
          com.competitionpartner.modules.notification.service.NotificationService notices,
          Clock clock,@Value("${app.review-appeal-decisions.enabled:false}") boolean enabled){
        this.access=access;this.appeals=appeals;this.originals=originals;this.scores=scores;this.data=data;
        this.clock=clock;this.enabled=enabled;this.notices=notices;
    }
    private void requireOpen(){if(!enabled)throw missing();}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问的申诉任务");}
    private static ApiException conflict(){return new ApiException(HttpStatus.CONFLICT,"FOLLOWUP_CHANGED","授权、领取或结案状态已变化，请重新读取");}

    private void lockOwner(long actor,String id){
        requireOpen();access.lockFollowup(actor,id,false);
    }
    private boolean canReadOriginal(String id){
        var grant=appeals.setting(id);
        return grant!=null && grant.allowReview() && appeals.closed(id)==0;
    }

    public Own mine(long actor,String id){
        lockOwner(actor,id);
        var current=data.recheck(id);
        Request request=null;
        if(current!=null){
            Result result=current.decidedAt()==null?null:new Result(current.outcome(),current.explanation(),current.decidedAt());
            request=new Request(data.statement(id),current.authorized(),current.version(),current.requestedAt(),
                current.assignedTo()!=null,result);
        }
        return new Own(id,appeals.closed(id)>0,canReadOriginal(id),data.notes(id),request);
    }

    /** 请求键和摘要与业务变更同事务保存，重试只返回原操作成功，不延长授权。 */
    private void command(long actor,String id,String action,UUID key,Object body,Supplier<Long> operation){
        byte[] digest;
        try{digest=MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of(id,action,body)));}
        catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
        var prior=data.previous(actor,key.toString());
        if(prior!=null){
            if(!id.equals(prior.appealId())||!MessageDigest.isEqual(digest,prior.digest()))throw conflict();
            return;
        }
        var note=operation.get();
        data.audit(id,actor,action,note,clock.instant(),key.toString(),digest);
    }

    public void submit(long actor,String id,boolean reconsider,UUID key,Submission input){
        lockOwner(actor,id);
        command(actor,id,reconsider?"REQUEST":"ADD_NOTE",key,input,()->{
            if(reconsider){
                if(appeals.closed(id)!=1 || data.recheck(id)!=null)throw conflict();
                data.request(id,input.statement().strip(),clock.instant());
                return null;
            }
            if(!canReadOriginal(id))throw conflict();
            data.add(id,input.statement().strip(),clock.instant());
            return data.insertedNote();
        });
    }

    public void permission(long actor,String id,Long note,UUID key,Authorization input){
        lockOwner(actor,id);
        command(actor,id,input.authorized()?"GRANT":"REVOKE",key,List.of(note==null?"recheck":note,input),()->{
            if(note==null){
                if(data.change(id,input.expectedVersion(),input.authorized())!=1)throw conflict();
            }else if(appeals.closed(id)>0 || input.authorized()&&!canReadOriginal(id)
                  || data.changeNote(id,note,input.expectedVersion(),input.authorized())!=1)throw conflict();
            return note;
        });
    }

    public List<SharedNote> originalNotes(long actor,String id){
        requireOpen();access.lockOriginalReader(actor,id);
        data.audit(id,actor,"READ_NOTES",null,clock.instant(),null,null);
        return data.authorizedNotes(id);
    }
    public List<WorkItem> queue(long actor,int page){
        requireOpen();access.requireReviewer(actor);
        if(page<1||page>10000)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","页码不正确");
        return data.queue(actor,(page-1L)*50);
    }

    public void claim(long actor,String id,UUID key,Confirm input){
        requireOpen();access.lockFollowup(actor,id,true);
        command(actor,id,"CLAIM",key,input,()->{
            if(data.allowed(actor,id)!=1)throw missing();
            if(data.claim(id,actor,clock.instant())!=1)throw conflict();
            return null;
        });
    }
    private ReviewFollowupMapper.Recheck requireAssigned(long actor,String id){
        if(data.allowed(actor,id)!=1)throw missing();
        var task=data.recheck(id);
        if(task==null || task.assignedTo()==null || task.assignedTo()!=actor)throw missing();
        return task;
    }
    public Detail detail(long actor,String id){
        requireOpen();
        var row=access.lockFollowup(actor,id,true);
        var current=requireAssigned(actor,id);
        var first=originals.read(id);
        var scoresList=scores.scores(row.teamId(),row.authorId(),row.ownerId());
        if(scoresList.size()!=5 || first==null)throw missing();
        data.audit(id,actor,"READ_RECHECK",null,clock.instant(),null,null);
        // 原申诉理由、原补充内容和作者私有文字均不在新授权中。
        return new Detail(data.statement(id),new Result(first.outcome(),first.explanation(),first.decidedAt()),scoresList,current.version());
    }
    public void decide(long actor,String id,UUID key,Decision input){
        requireOpen();var info=access.lockFollowup(actor,id,true);
        command(actor,id,"DECIDE",key,input,()->{
            requireAssigned(actor,id);
            if(data.decide(id,actor,input,clock.instant())!=1)throw conflict();
            notices.publishRecheck(id,info.authorId(),info.ownerId());
            return null;
        });
    }
}
