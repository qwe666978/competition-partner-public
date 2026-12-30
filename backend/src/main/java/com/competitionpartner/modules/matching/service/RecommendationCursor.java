package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.Base64;
import org.springframework.http.HttpStatus;

/** Read-only continuation, never an identity or permission token. Callers recheck authorization every time. */
public final class RecommendationCursor {
    private RecommendationCursor() {}
    public static final int MAX_POOL=500;
    public static final Duration LIFETIME=Duration.ofMinutes(5);
    public record State(int offset,Instant evaluatedAt,String requestHash,String resultHash) {}
    public static String encode(State state) {
        validate(state);
        String raw="v1|"+state.offset()+"|"+state.evaluatedAt()+"|"+state.requestHash()+"|"+state.resultHash();
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.US_ASCII));
    }
    public static State decode(String value,Instant now,String expectedRequestHash) {
        try {
            if(value==null || value.length()>512 || !value.matches("[A-Za-z0-9_-]+"))throw invalid();
            byte[] bytes=Base64.getUrlDecoder().decode(value);
            if(!Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(value))throw invalid();
            String[] parts=new String(bytes,StandardCharsets.US_ASCII).split("\\|",-1);
            if(parts.length!=5 || !parts[0].equals("v1") || !parts[1].matches("[1-9][0-9]{0,2}"))throw invalid();
            var state=new State(Integer.parseInt(parts[1]),Instant.parse(parts[2]),parts[3],parts[4]);
            validate(state);
            if(!state.requestHash().equals(expectedRequestHash))throw invalid();
            if(state.evaluatedAt().isAfter(now) || !now.isBefore(state.evaluatedAt().plus(LIFETIME)))
                throw new ApiException(HttpStatus.CONFLICT,"RECOMMENDATION_REFRESH_REQUIRED","推荐评估已过期，请从头重新读取");
            return state;
        } catch(IllegalArgumentException | DateTimeException e) { throw invalid(); }
    }
    public static void requireSameResult(State state,String currentHash) {
        if(!state.resultHash().equals(currentHash))
            throw new ApiException(HttpStatus.CONFLICT,"RECOMMENDATION_REFRESH_REQUIRED","资料、授权或招募已变化，请从头重新读取推荐");
    }
    private static void validate(State state) {
        if(state==null || state.offset()<1 || state.offset()>=MAX_POOL || state.evaluatedAt()==null ||
           state.requestHash()==null || !state.requestHash().matches("[a-f0-9]{64}") ||
           state.resultHash()==null || !state.resultHash().matches("[a-f0-9]{64}"))throw invalid();
    }
    private static ApiException invalid() {return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","推荐续查地址无效或不属于当前筛选，请从头读取");}
}
