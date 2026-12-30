package com.competitionpartner.modules.review.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.review.dto.ReviewAppealDtos;
import com.competitionpartner.modules.review.dto.ReviewAppealDtos.*;
import com.competitionpartner.modules.review.mapper.*;
import com.competitionpartner.modules.user.service.AccountService;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.competition.service.TeamCompetitionAccess;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;
@Service
public class ReviewAppealService {
    private final AccountService accounts;
    private final CooperationWindowMapper windows;
    private final ReviewDisclosureMapper disclosures;
    private final ReviewAppealMapper appeals;
    private final UserBlockMapper users;
    private final TeamCompetitionAccess competitions;
    private final Clock clock;
    private final boolean enabled;
    private final ObjectMapper json=new ObjectMapper();
    public ReviewAppealService(AccountService accounts,CooperationWindowMapper windows,ReviewDisclosureMapper disclosures,ReviewAppealMapper appeals,
        UserBlockMapper users,TeamCompetitionAccess competitions,Clock clock,
        @Value("${app.private-reviews.enabled:false}") boolean privateEnabled,@Value("${app.review-score-sharing.enabled:false}") boolean sharingEnabled,
        @Value("${app.review-disclosure.enabled:false}") boolean disclosureEnabled,@Value("${app.review-appeals.enabled:false}") boolean appealEnabled){
        this.accounts=accounts;this.windows=windows;this.disclosures=disclosures;this.appeals=appeals;this.users=users;this.competitions=competitions;this.clock=clock;
        this.enabled=privateEnabled && sharingEnabled && disclosureEnabled && appealEnabled;
    }
    @Transactional(readOnly=true,isolation=Isolation.READ_COMMITTED)
    public View read(long actor,long team,long author){available();authorize(actor,team,author);var row=appeals.read(team,author,actor);if(row==null)throw missing();return row;}
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Receipt submit(long actor,long team,long author,String key,Submit input){
        available();accounts.me(actor);validate(input);
        if(actor==author || key==null || !key.matches("[A-Za-z0-9_-]{16,100}"))throw invalid();
        var scope=windows.scope(team);if(scope==null)throw missing();competitions.lock(scope);
        var account=users.lockUser(actor);if(account==null || !"ACTIVE".equals(account.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(windows.lockTeam(team)==null)throw missing();authorize(actor,team,author);
        String hash=hash(author,input);var previous=appeals.replay(actor,team,key);
        if(previous!=null){if(!hash.equals(previous.requestHash))throw conflict("IDEMPOTENCY_CONFLICT","操作键已用于其他申诉请求");return json.readValue(previous.responseJson,Receipt.class);}
        var record=disclosures.read(team,author,actor);
        if(record==null)throw conflict("DISPLAY_REQUIRED","尚无本人方向首次展示记录");
        if(!ReviewAppealWindowCalculator.POLICY.equals(record.policyVersion()))throw new IllegalStateException("Unknown disclosure policy");
        if(appeals.exists(team,author,actor)>0)throw conflict("APPEAL_ALREADY_SUBMITTED","该团队该方向已有本人申诉");
        var now=clock.instant();var period=ReviewAppealWindowCalculator.evaluate(record.firstDisplayedAt(),now);
        if(!"PERIOD_OPEN".equals(period.state()))throw conflict("APPEAL_WINDOW_CLOSED","当前不在申诉时间窗内");
        String id=UUID.randomUUID().toString();var at=now.truncatedTo(ChronoUnit.MICROS);
        appeals.insert(team,author,actor,id,input.reason(),at);
        var receipt=new Receipt(id,"SUBMITTED",ReviewAppealDtos.POLICY,at);
        appeals.remember(actor,team,key,hash,json.writeValueAsString(receipt));return receipt;
    }
    public static void validate(Submit input){
        if(input==null || !ReviewAppealDtos.POLICY.equals(input.policyVersion()) || !Boolean.TRUE.equals(input.confirmed()) || input.reason()==null || input.reason().isBlank() || input.reason().codePointCount(0,input.reason().length())>2000)throw invalid();
        var text=input.reason();for(int i=0;i<text.length();i++){char c=text.charAt(i);if(Character.isHighSurrogate(c)){if(++i>=text.length() || !Character.isLowSurrogate(text.charAt(i)))throw invalid();}else if(Character.isLowSurrogate(c))throw invalid();}
    }
    private void available(){if(!enabled)throw missing();}
    private void authorize(long actor,long team,long author){accounts.me(actor);if(actor==author)throw invalid();if(windows.history(team,actor).isEmpty() || windows.history(team,author).isEmpty())throw missing();}
    private String hash(long author,Submit input){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest((author+":"+json.writeValueAsString(input)).getBytes(java.nio.charset.StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
    private static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请明确确认并填写1～2000字申诉理由及正确政策");}
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问的本人申诉");}
    private static ApiException conflict(String code,String message){return new ApiException(HttpStatus.CONFLICT,code,message);}
}
