package com.competitionpartner.modules.team.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.RecruitmentDtos.Save;
import com.competitionpartner.modules.team.mapper.*;
import java.time.Instant;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Private omission is reversible; only an approved replacement retires a stable position. */
@Service
public class PositionDraftService {
    private final RecruitmentMapper drafts;
    private final PositionRetirementMapper retirements;
    public PositionDraftService(RecruitmentMapper drafts,PositionRetirementMapper retirements) {
        this.drafts=drafts;this.retirements=retirements;
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void update(long team,long actor,long version,Save input,Set<String> codes,Instant now) {
        var active=drafts.positions(team);
        var omitted=drafts.omittedPositions(team);
        Map<String,RecruitmentMapper.PositionRow> known=new HashMap<>();
        for(var p:active)known.put(p.code(),p);
        for(var p:omitted)known.put(p.code(),p);
        Set<String> requested=new HashSet<>(input.omittedPositionCodes());
        if(requested.size()!=input.omittedPositionCodes().size() || requested.stream().anyMatch(c->!known.containsKey(c) || codes.contains(c)))
            invalid("停用编码须来自本队未退役岗位，不能重复或同时保留在工作稿");
        for(String code:requested)if(known.get(code).memberCount()>0)changed("已有有效成员的岗位不能停用，请保留原岗位");
        for(var position:active)if(!codes.contains(position.code())) {
            if(position.memberCount()>0)changed("已有有效成员的岗位不能停用，请保留原岗位");
            if(!requested.contains(position.code()) && (drafts.historicalReferences(position.id())>0 || retirements.approvedReferences(team,position.id())>0))
                changed("已有历史或已审引用的空岗位需要明确列入omittedPositionCodes，不能静默删除");
        }
        for(var position:active)if(!codes.contains(position.code())) {
            if(drafts.omit(position.id())!=1)changed("岗位状态已变化");
            retirements.event(team,position.id(),actor,version,"DRAFT_OMITTED",null,now);
        }
        for(var position:input.positions())drafts.position(team,position);
        for(var position:omitted)if(codes.contains(position.code()))
            retirements.event(team,position.id(),actor,version,"DRAFT_RESTORED",null,now);
        for(var position:drafts.positions(team)) {
            var data=input.positions().stream().filter(p->p.code().equals(position.code())).findFirst().orElseThrow();
            drafts.clearSkills(position.id());
            for(var skill:data.skills())drafts.skill(position.id(),skill);
        }
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void approveOmissions(long team,long submission,long actor,long version,Instant now) {
        for(long position:retirements.finalizable(team,submission)) {
            if(retirements.retire(position,now)!=1)changed("拟退役岗位已有成员或状态已变化，不能批准");
            retirements.event(team,position,actor,version,"RETIRED",submission,now);
        }
    }
    private static void invalid(String message){throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST",message);}
    private static void changed(String message){throw new ApiException(HttpStatus.CONFLICT,"TEAM_DRAFT_CONFLICT",message);}
}
