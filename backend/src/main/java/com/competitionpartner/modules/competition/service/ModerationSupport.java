package com.competitionpartner.modules.competition.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.competition.domain.CompetitionDraftRow;
import com.competitionpartner.modules.competition.dto.ModerationDtos.ActionResult;
import com.competitionpartner.modules.competition.mapper.ModerationMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.text.Normalizer;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class ModerationSupport {
    private final ModerationMapper mapper;
    private final AccountService accounts;
    private final Clock clock;
    private final ObjectMapper json=new ObjectMapper();
    public ModerationSupport(ModerationMapper mapper,AccountService accounts,Clock clock) { this.mapper=mapper; this.accounts=accounts; this.clock=clock; }
    public CompetitionDraftRow ownScope(long actor,long scope) {
        accounts.me(actor);
        var row=mapper.lockScope(scope);
        if (row==null || row.ownerUserId!=actor) missing();
        return row;
    }
    public void reviewer(long actor) {
        var roles=accounts.me(actor).roles();
        if (!roles.contains("MODERATOR") && !roles.contains("ADMIN"))
            throw new ApiException(HttpStatus.FORBIDDEN,"ACCESS_DENIED","无权审核赛事");
    }
    public CompetitionDraftRow reviewScope(long actor,long revision) {
        reviewer(actor);
        Long scope=mapper.scopeForRevision(revision);
        if (scope==null) missing();
        var row=mapper.lockScope(scope);
        if (row==null || row.ownerUserId==actor) missing();
        return row;
    }
    public CompetitionDraftRow current(CompetitionDraftRow scope) {
        if (scope.currentRevisionId==null) missing();
        var row=mapper.revision(scope.currentRevisionId);
        if (row==null) missing();
        return row;
    }
    public ActionResult replay(long actor,String operation,long target,String key,Object request) {
        validateKey(key);
        var previous=mapper.idempotency(actor,operation,target,key);
        if (previous==null) return null;
        if (!previous.requestHash.equals(hash(json.writeValueAsString(request))))
            throw new ApiException(HttpStatus.CONFLICT,"IDEMPOTENCY_CONFLICT","同一操作标识不能用于不同请求");
        return json.readValue(previous.responseJson,ActionResult.class);
    }
    public ActionResult remember(long actor,String operation,long target,String key,Object request,CompetitionDraftRow row) {
        var result=new ActionResult(row.id.toString(),row.revisionId.toString(),row.revisionNo,row.version,row.reviewStatus,row.publicationStatus);
        mapper.remember(actor,operation,target,key,hash(json.writeValueAsString(request)),json.writeValueAsString(result));
        return result;
    }
    public void expect(CompetitionDraftRow row,long version,String state) {
        if (!state.equals(row.reviewStatus)) stateConflict();
        if (row.version!=version) throw new ApiException(HttpStatus.CONFLICT,"DRAFT_VERSION_CONFLICT","内容版本已变化，请重新读取");
    }
    public void requireCurrent(CompetitionDraftRow scope,long revision) {
        if (scope.currentRevisionId==null || scope.currentRevisionId!=revision) stateConflict();
    }
    public Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
    public String encoded(Object value) { return json.writeValueAsString(value); }
    public String identityHash(CompetitionDraftRow row) {
        var fields=List.of(row.seriesName,row.organizer,row.editionCode,row.scopeCode).stream()
            .map(s -> Normalizer.normalize(s,Normalizer.Form.NFKC).strip().toLowerCase(Locale.ROOT)).toList();
        return hash(json.writeValueAsString(fields));
    }
    public static void validatePage(int page,int size) {
        if (page<1 || size<1 || size>50) throw new ApiException(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","页码须从1开始，每页1至50条");
    }
    private static void validateKey(String key) {
        if (key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_IDEMPOTENCY_KEY","请提供合法的操作标识");
    }
    private static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    public static void requireNotArchived(CompetitionDraftRow scope) {
        if ("ARCHIVED".equals(scope.publicationStatus))
            throw new ApiException(HttpStatus.CONFLICT,"COMPETITION_ARCHIVED","赛事已归档，解除归档后仍需重新提交审核");
    }
    public static void missing() { throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到该对象"); }
    public static void stateConflict() { throw new ApiException(HttpStatus.CONFLICT,"MODERATION_STATE_CONFLICT","当前状态不能执行该操作，请重新读取"); }
}
