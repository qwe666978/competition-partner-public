package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.MatchingPreview;
import com.competitionpartner.modules.matching.mapper.*;
import com.competitionpartner.modules.matching.domain.RuleMatch.Group;
import java.nio.charset.StandardCharsets;
import com.competitionpartner.common.features.EsportsAvailability;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class MatchingCandidateService {
    private final MatchingCandidateMapper candidates;
    private final MatchingPreparationMapper facts;
    private final MatchingPreparationService preparation;
    private final Clock clock;
    private final EsportsAvailability esports;
    public MatchingCandidateService(MatchingCandidateMapper candidates,MatchingPreparationMapper facts,MatchingPreparationService preparation,Clock clock,EsportsAvailability esports){
        this.esports=esports;
        this.candidates=candidates;this.facts=facts;this.preparation=preparation;this.clock=clock;
    }
    public record Item(String teamName,String positionTitle,MatchingPreview preview) {}
    public record Page(List<Item> items,String nextCursor,boolean hasMore,String notice) {public Page{items=List.copyOf(items);}}
    record Cursor(Instant time,long submission,long position) {}
    static final Set<String> DOMAINS=Set.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS","SPORTS","ESPORTS");
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page read(long actor,String sort,String category,String cursor){
        var account=facts.account(actor);
        if(account==null || !"ACTIVE".equals(account.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(!"ADULT".equals(account.ageBand()))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前匹配使用仅面向成年人");
        esports.checkCategory(category);
        sort=sort==null?"APPROVED_DESC":sort;
        if(!Set.of("APPROVED_DESC","DEADLINE_ASC").contains(sort) || category!=null && !DOMAINS.contains(category))throw invalid();
        var after=decode(cursor,sort,category);
        var rows=candidates.scan(clock.instant(),sort,category,after==null?null:after.time(),after==null?0:after.submission(),after==null?0:after.position());
        var items=new ArrayList<Item>();int checked=0;MatchingCandidateMapper.Row last=null;
        for(var row:rows){
            if(checked==50 || items.size()==20)break;
            checked++;last=row;
            var result=preparation.prepareForPreview(actor,row.teamId(),row.submissionId(),row.code());
            if(result.isEmpty() || result.get().result().group()!=Group.NEEDS_CONFIRMATION)continue;
            var p=result.get();
            items.add(new Item(row.name(),row.title(),new MatchingPreview(Long.toString(row.teamId()),row.recruitmentVersion(),row.code(),p.evaluatedAt(),p.result().ruleVersion(),"NEEDS_CONFIRMATION",PreviewExplanation.explain(p.result().group(),p.result().hardChecks()))));
        }
        boolean more=checked<rows.size();
        return new Page(items,more?encode(last,sort,category):null,more,"仅为仍需本人及官方确认的岗位；按普通顺序浏览，不是适配度排名或报名资格保证。空页仍可能有后续岗位。");
    }
    private static String encode(MatchingCandidateMapper.Row r,String sort,String category){
        return Base64.getUrlEncoder().withoutPadding().encodeToString(("v1|"+sort+"|"+(category==null?"*":category)+"|"+r.orderTime()+"|"+r.submissionId()+"|"+r.positionId()).getBytes(StandardCharsets.US_ASCII));
    }
    private static Cursor decode(String value,String sort,String category){
        if(value==null)return null;
        try{
            if(value.isEmpty() || value.length()>256 || !value.matches("[A-Za-z0-9_-]+"))throw invalid();
            byte[] bytes=Base64.getUrlDecoder().decode(value);
            if(!Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(value))throw invalid();
            String[] p=new String(bytes,StandardCharsets.US_ASCII).split("\\|",-1);
            if(p.length!=6 || !p[0].equals("v1") || !p[1].equals(sort) || !p[2].equals(category==null?"*":category) || !p[4].matches("[1-9][0-9]{0,18}") || !p[5].matches("[1-9][0-9]{0,18}"))throw invalid();
            var time=Instant.parse(p[3]);if(time.isBefore(Instant.parse("1970-01-01T00:00:01Z")) || time.isAfter(Instant.parse("9999-12-31T23:59:59Z")))throw invalid();
            return new Cursor(time,Long.parseLong(p[4]),Long.parseLong(p[5]));
        }catch(IllegalArgumentException | DateTimeException e){throw invalid();}
    }
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请使用支持的领域、排序及与当前筛选一致的完整游标");}
}
