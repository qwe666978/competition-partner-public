package com.competitionpartner.modules.notification.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.common.features.EsportsAvailability;
import com.competitionpartner.modules.matching.service.RecommendationService;
import com.competitionpartner.modules.notification.dto.ReminderDtos.*;
import com.competitionpartner.modules.notification.mapper.NotificationMapper;
import com.competitionpartner.modules.notification.mapper.ReminderMapper;
import com.competitionpartner.modules.notification.mapper.ReminderMapper.SettingsRow;
import com.competitionpartner.modules.review.service.ReviewEligibilityQueryService;
import com.competitionpartner.modules.user.mapper.AccountMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** 用户在站内活动时按需检查。设置、去重、写信和记录检查时间在同一事务内。 */
@Service
public class ReminderService {
    private final AccountMapper accounts;
    private final UserBlockMapper users;
    private final ReminderMapper reminders;
    private final NotificationMapper messages;
    private final ReviewEligibilityQueryService eligibility;
    private final RecommendationService recommendations;
    private final EsportsAvailability esports;
    private final Clock clock;
    public ReminderService(AccountMapper accounts,UserBlockMapper users,ReminderMapper reminders,
                           NotificationMapper messages,ReviewEligibilityQueryService eligibility,
                           RecommendationService recommendations,EsportsAvailability esports,Clock clock){
        this.accounts=accounts;this.users=users;this.reminders=reminders;this.messages=messages;
        this.eligibility=eligibility;this.recommendations=recommendations;this.esports=esports;this.clock=clock;
    }
    private static Settings view(SettingsRow row,Instant now){
        if(row==null)return new Settings(false,false,false,0,null,null,false);
        boolean enabled=row.deadline() || row.matching() || row.review();
        Instant next=!enabled || row.lastCheckedAt()==null?null:row.lastCheckedAt().plus(Duration.ofMinutes(15));
        return new Settings(row.deadline(),row.matching(),row.review(),row.version(),row.lastCheckedAt(),
                next,enabled && (next==null || !now.isBefore(next)));
    }
    @Transactional(readOnly=true)
    public Settings read(long actor){
        var account=accounts.sessionState(actor);
        if(account==null || !"ACTIVE".equals(account.status()))throw unauthorized();
        return view(reminders.current(actor),clock.instant());
    }
    private boolean lock(long actor){
        // 先锁住账号，使第一次创建设置与两个标签页同时检查也按用户串行。
        var account=users.lockUser(actor);
        if(account==null || !"ACTIVE".equals(account.status()))throw unauthorized();
        return "ADULT".equals(account.ageBand());
    }
    @Transactional
    public Settings save(long actor,Change change){
        boolean adult=lock(actor);
        Instant now=clock.instant();
        var before=view(reminders.lock(actor),now);
        if(change.matching() && !adult)throw new ApiException(HttpStatus.FORBIDDEN,"MATCH_UNAVAILABLE","当前账号不可开启匹配提醒");
        boolean same=before.deadline()==change.deadline() && before.matching()==change.matching() && before.review()==change.review();
        if(before.version()!=change.expectedVersion()){
            if(same && before.version()==change.expectedVersion()+1)return before;
            throw conflict();
        }
        if(same)return before;
        reminders.save(actor,change.deadline(),change.matching(),change.review(),now);
        return view(reminders.current(actor),now);
    }
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Result check(long actor,long version){
        boolean adult=lock(actor);
        var now=clock.instant();
        var before=view(reminders.lock(actor),now);
        if(version!=before.version())throw conflict();
        if(!before.due())return new Result(before,0,false);
        int created=0;
        if(before.deadline())created+=deadline(actor,now);
        if(before.review())created+=reviews(actor,now);
        boolean incomplete=false;
        if(before.matching()){
            if(!adult)incomplete=true;
            else for(String category:esports.enabled()?new String[]{null,"SPORTS","ESPORTS"}:new String[]{null,"SPORTS"}){
                var page=recommendations.reminderPage(actor,category);
                if(page.isEmpty()){incomplete=true;continue;}
                Set<Long> visited=new HashSet<>();
                for(var item:page.get().items()){
                    if(!"RANKED".equals(item.status()) || item.score()==null)continue;
                    long team=Long.parseLong(item.teamId());
                    if(!visited.add(team))continue;
                    var source=reminders.recruitment(actor,team,item.recruitmentVersion());
                    if(source!=null){
                        messages.insert(actor,"reminder:match:"+team+":"+item.recruitmentVersion(),"MATCH_REMINDER",
                            source.scopeId(),source.revisionId(),"有新的可评分招募",
                            "已审招募中有岗位可根据你的授权计算合作适配度。请查看最新推荐并另行核对官方资格。",
                            "/account/recommendations?categoryCode="+item.categoryCode()+"&scopeId="+source.scopeId());
                        created++;
                    }
                    // 同一招募版本只提醒一次，每组只提示排序靠前的三个不同团队。
                    if(visited.size()>=3)break;
                }
            }
        }
        if(reminders.checked(actor,before.version(),now)!=1)throw conflict();
        return new Result(view(reminders.current(actor),now),created,incomplete);
    }
    private int deadline(long actor,Instant now){
        var rows=reminders.deadlines(actor,now,now.plus(Duration.ofDays(7)),esports.enabled());
        for(var source:rows)messages.insert(actor,"reminder:deadline:"+source.revisionId(),"DEADLINE_REMINDER",
            source.scopeId(),source.revisionId(),"收藏的赛事即将截止",
            "检查时，这项赛事距离报名截止不足或等于 7 天。请核对官方时间与报名安排。",
            "/competitions/"+source.scopeId());
        return rows.size();
    }
    private int reviews(long actor,Instant now){
        int created=0;
        for(var row:reminders.windows(actor,now,esports.enabled())){
            if(!eligibility.read(actor,row.teamId(),row.target()).submissionAvailable())continue;
            messages.insert(actor,"reminder:review:"+row.teamId()+":"+row.target(),"REVIEW_REMINDER",
                row.scopeId(),row.revisionId(),"合作评价窗口已开放",
                "你有一段合作可以评价。请在窗口截止前按实际情况自愿提交。",
                "/account/teams/"+row.teamId()+"/reviews/"+row.target()+"/eligibility");
            created++;
        }
        return created;
    }
    private static ApiException conflict(){
        return new ApiException(HttpStatus.CONFLICT,"REMINDER_CHANGED","提醒设置已变化，请先重新读取");
    }
    private static ApiException unauthorized(){
        return new ApiException(HttpStatus.UNAUTHORIZED,"AUTH_REQUIRED","请重新登录");
    }
}
