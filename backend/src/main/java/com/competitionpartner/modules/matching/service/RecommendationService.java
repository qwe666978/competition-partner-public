package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.matching.domain.RuleMatch.Group;
import com.competitionpartner.modules.matching.dto.RecommendationDtos.*;
import com.competitionpartner.modules.matching.mapper.*;
import com.competitionpartner.modules.matching.mapper.RecommendationPoolMapper.Row;
import com.competitionpartner.modules.team.mapper.RecruitmentSubmissionMapper;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Service
public class RecommendationService {
    private static final Set<String> DOMAINS=Set.of("ACADEMIC","TECHNOLOGY","ENTREPRENEURSHIP","ARTS","SPORTS","ESPORTS");
    private final com.competitionpartner.common.features.EsportsAvailability esports;
    private final MatchingPreparationMapper facts;private final RecommendationPoolMapper pool;
    private final MatchingPreparationService preparation;private final RecommendationPermissions permissions;
    private final CaptainRecommendationAccess captain;private final CaptainDiscoveryMapper candidates;
    private final RecruitmentSubmissionMapper submissions;private final Clock clock;private final RecommendationReadLimiter limiter;
    private final ObjectMapper json=new ObjectMapper();
    public RecommendationService(MatchingPreparationMapper facts,RecommendationPoolMapper pool,MatchingPreparationService preparation,
        RecommendationPermissions permissions,CaptainRecommendationAccess captain,CaptainDiscoveryMapper candidates,RecruitmentSubmissionMapper submissions,Clock clock,RecommendationReadLimiter limiter,
        com.competitionpartner.common.features.EsportsAvailability esports){
        this.esports=esports;
        this.facts=facts;this.pool=pool;this.preparation=preparation;this.permissions=permissions;this.captain=captain;this.candidates=candidates;this.submissions=submissions;this.clock=clock;this.limiter=limiter;
    }
    private record Entry(Item item,RecommendationOrdering.Key key) {}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page own(long actor,String requestedSort,String category,Long scope,String cursor) {
        account(actor);limiter.check(actor);esports.checkCategory(category);if(category!=null && !DOMAINS.contains(category))throw invalid();
        var sort=sort(requestedSort);var now=now();String request=hash("SELF|"+actor+"|"+sort+"|"+category+"|"+scope);
        var state=cursor==null?null:RecommendationCursor.decode(cursor,now,request);var evaluation=state==null?now:state.evaluatedAt();
        var rows=pool.positions(now,category,scope);bounded(rows.size());var entries=new ArrayList<Entry>();var policy=permissions.own(actor);
        for(var row:rows){var prepared=preparation.prepareForRecommendation(actor,row.teamId(),row.submissionId(),row.code(),policy,evaluation,now);
            if(prepared.isEmpty())continue;var result=RecommendationEvaluation.calculate(prepared.get());if(result.group()==Group.EXCLUDED)continue;
            entries.add(new Entry(RecommendationEvaluation.project(row,prepared.get(),result,null),key(row,result.group(),result.displayScore(),row.teamId())));
        }
        // Only distinguish an empty public pool from exclusions as a group.
        // No information about private choices or individual exclusions.
        return page(entries,sort,state,evaluation,request,
            rows.isEmpty() ? EmptyReason.NO_PUBLIC_POSITIONS : EmptyReason.NO_AVAILABLE_MATCH);
    }
    /** 站内提醒也使用同一授权、筛选和排名。范围过大或限流时，其他两类提醒仍可独立工作。 */
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Optional<Page> reminderPage(long actor,String category) {
        try {
            return Optional.of(own(actor,"SCORE_DESC",category,null,null));
        } catch(ApiException e) {
            if(Set.of("RATE_LIMITED","RECOMMENDATION_SCOPE_TOO_LARGE").contains(e.code()))return Optional.empty();
            throw e;
        }
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page teammates(long actor,long team,long expectedVersion,String code,String requestedSort,Long candidateId,String cursor) {
        account(actor);limiter.check(actor);var context=captain.require(actor,team,expectedVersion,code);supported(context.categoryCode());
        var now=now();var row=pool.position(now,team,code);if(row==null || row.recruitmentVersion()!=expectedVersion)throw missing();
        var sort=sort(requestedSort);String request=hash("TEAM|"+actor+"|"+team+"|"+expectedVersion+"|"+code+"|"+sort+"|"+candidateId);
        var state=cursor==null?null:RecommendationCursor.decode(cursor,now,request);var evaluation=state==null?now:state.evaluatedAt();
        var users=candidates.pool(actor,context.scopeId(),candidateId);bounded(users.size());var entries=new ArrayList<Entry>();
        for(long candidate:users){var policy=permissions.candidate(actor,candidate);
            var prepared=preparation.prepareForRecommendation(candidate,team,context.submissionId(),code,policy,evaluation,now);
            if(prepared.isEmpty())continue;var result=RecommendationEvaluation.calculate(prepared.get());if(result.group()==Group.EXCLUDED)continue;
            entries.add(new Entry(RecommendationEvaluation.project(row,prepared.get(),result,candidate),key(row,result.group(),result.displayScore(),candidate)));
        }
        return page(entries,sort,state,evaluation,request,EmptyReason.NO_VISIBLE_CANDIDATES);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Positions positions(long actor,long team) {
        account(actor);limiter.check(actor);var state=facts.team(team);if(state==null || state.captainId()!=actor)throw missing();
        var reference=facts.approvedReference(team);if(reference==null)throw missing();var items=new ArrayList<Position>();
        for(var p:submissions.positions(reference.submissionId())) {
            try {var context=captain.require(actor,team,reference.recruitmentVersion(),p.code());supported(context.categoryCode());items.add(new Position(p.code(),p.title(),reference.recruitmentVersion()));}
            catch(ApiException e){if(e.status()!=HttpStatus.NOT_FOUND)throw e;}
        }
        return new Positions(Long.toString(team),items);
    }
    private Page page(List<Entry> entries,RecommendationOrdering.Sort sort,RecommendationCursor.State state,
                      Instant evaluation,String request,EmptyReason emptyReason) {
        var comparator=RecommendationOrdering.comparator(sort);entries.sort((a,b)->comparator.compare(a.key(),b.key()));
        var all=entries.stream().map(Entry::item).toList();String resultHash=hash(json.writeValueAsString(all));
        if(state!=null)RecommendationCursor.requireSameResult(state,resultHash);
        int offset=state==null?0:state.offset();if(state!=null && offset>=all.size())throw new ApiException(HttpStatus.CONFLICT,"RECOMMENDATION_REFRESH_REQUIRED","推荐结果范围已变化，请从头读取");
        int end=Math.min(offset+20,all.size());boolean more=end<all.size();String next=more?RecommendationCursor.encode(new RecommendationCursor.State(end,evaluation,request,resultHash)):null;
        return new Page(all.subList(offset,end),next,more,evaluation,RecommendationEvaluation.POLICY,
            "这是所选范围内的站内合作适配，规则分不是成功概率；官方资格始终待本人及主办方确认。仅排序本次完整可计算范围，最多500项，超限须缩小筛选；读取不预留席位、不自动邀请或入队。",
            entries.isEmpty() ? emptyReason : null);
    }
    private static RecommendationOrdering.Key key(Row row,Group group,java.math.BigDecimal score,long subject){return new RecommendationOrdering.Key(group,group==Group.RANKED?score:null,row.verifiedAt(),row.publishedAt(),row.deadline(),subject,row.positionId());}
    private void account(long actor){var a=facts.account(actor);if(a==null || !"ACTIVE".equals(a.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");if(!"ADULT".equals(a.ageBand()))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前推荐仅面向有效成年账号");}
    private static void supported(String category){if(!DOMAINS.contains(category))throw new ApiException(HttpStatus.BAD_REQUEST,"DOMAIN_UNSUPPORTED","当前领域暂不提供合作推荐，请使用普通招募浏览");}
    private static void bounded(int count){if(count>RecommendationCursor.MAX_POOL)throw new ApiException(HttpStatus.BAD_REQUEST,"RECOMMENDATION_SCOPE_TOO_LARGE","候选超过500项，请缩小到具体赛事或对象编号；不会截取部分结果冒充全站最佳");}
    private static RecommendationOrdering.Sort sort(String value){try{return value==null?RecommendationOrdering.Sort.SCORE_DESC:RecommendationOrdering.Sort.valueOf(value);}catch(IllegalArgumentException e){throw invalid();}}
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    private static String hash(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","推荐分类或排序不受支持");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"MATCH_UNAVAILABLE","未找到当前可操作的已审岗位");}
}
