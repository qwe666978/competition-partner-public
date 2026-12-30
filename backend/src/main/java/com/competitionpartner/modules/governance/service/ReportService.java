package com.competitionpartner.modules.governance.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.common.features.EsportsAvailability;
import com.competitionpartner.modules.governance.dto.ReportDtos.*;
import com.competitionpartner.modules.governance.mapper.ReportMapper;
import com.competitionpartner.modules.user.mapper.*;
import java.time.Clock;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class ReportService {
    private final UserBlockMapper users;
    private final AccountMapper accounts;
    private final ReportMapper reports;
    private final EsportsAvailability esports;
    private final Clock clock;
    public ReportService(UserBlockMapper users,AccountMapper accounts,ReportMapper reports,
                         EsportsAvailability esports,Clock clock){
        this.users=users;this.accounts=accounts;this.reports=reports;this.esports=esports;this.clock=clock;
    }
    private void active(long actor){
        var user=users.lockUser(actor);
        if(user==null||!"ACTIVE".equals(user.status()))
            throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","请重新登录");
    }
    private void role(long actor,boolean admin){
        active(actor);
        var roles=accounts.roles(actor);
        if(!roles.contains("ADMIN")&&(admin || !roles.contains("MODERATOR")))
            throw new ApiException(HttpStatus.FORBIDDEN,"ACCESS_DENIED","此操作需要相应的审核权限");
    }
    private static long positive(String text){
        try{
            if(text!=null && text.matches("[1-9][0-9]{0,18}"))return Long.parseLong(text);
        }catch(NumberFormatException ignored){}
        throw invalid();
    }
    private static long offset(int page){
        if(page<1||page>10000)throw invalid();
        return (page-1L)*20;
    }
    public String submit(long actor,UUID key,Submit input){
        active(actor);
        if(input.kind()==Kind.PUBLIC_RESUME){
            if(!input.reference().matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}")) throw invalid();
        }else{
            long id=positive(input.reference());
            if((input.kind()==Kind.USER||input.kind()==Kind.REVIEW) && id==actor)throw invalid();
        }
        if((input.kind()==Kind.REVIEW)!=(input.teamId()!=null))throw invalid();
        Long team=input.teamId()==null?null:positive(input.teamId());
        var old=reports.previous(actor,key.toString());
        if(old!=null){
            if(old.kind()!=input.kind() || !old.reference().equals(input.reference())
                || !Objects.equals(old.teamId(),input.teamId()) || !old.reason().equals(input.reason()))throw conflict();
            return old.id();
        }
        var id=UUID.randomUUID().toString();
        var now=clock.instant();
        reports.submit(id,actor,key.toString(),input,team,now);
        reports.event(id,actor,"SUBMIT",now);
        return id;
    }
    public List<History> mine(long actor,int page){
        active(actor);return reports.history(actor,offset(page));
    }
    public List<Ticket> queue(long actor,boolean mine,int page){
        role(actor,false);return reports.queue(actor,mine,offset(page));
    }
    public void claim(long actor,String id){
        role(actor,false);
        var task=reports.lock(actor,id);
        if(task==null || task.outcome()!=null) throw missing();
        if(task.assignedTo()!=null){
            if(task.assignedTo()==actor)return;
            throw missing();
        }
        var now=clock.instant();
        if(reports.claim(actor,id,now)!=1)throw conflict();
        reports.event(id,actor,"CLAIM",now);
    }
    private ReportMapper.Lock assigned(long actor,String id){
        role(actor,false);
        var task=reports.lock(actor,id);
        if(task==null || task.assignedTo()==null || task.assignedTo()!=actor)throw missing();
        return task;
    }
    public Detail detail(long actor,String id){
        if(assigned(actor,id).outcome()!=null)throw missing();
        var result=reports.detail(actor,id);
        if(result==null)throw missing();
        reports.event(id,actor,"READ",clock.instant());
        return result;
    }
    public void decide(long actor,String id,UUID key,Decision body){
        var task=assigned(actor,id);
        if(task.outcome()!=null){
            if(key.toString().equals(task.command()) && body.outcome()==task.outcome()
                    && body.explanation().equals(task.explanation()))return;
            throw conflict();
        }
        var now=clock.instant();
        try{
            if(reports.decide(actor,id,key.toString(),body,now)!=1)throw conflict();
        }catch(DuplicateKeyException ex){throw conflict();}
        reports.event(id,actor,"DECIDE",now);
    }
    public Stats stats(long actor){role(actor,true);return reports.stats(esports.enabled());}
    public List<Event> events(long actor){role(actor,true);return reports.recent();}

    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","找不到可处理的举报");}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请核对举报类别、对象和页码");}
    private static ApiException conflict(){return new ApiException(HttpStatus.CONFLICT,"REPORT_CHANGED","处理状态或操作内容已变化，请刷新");}
}
