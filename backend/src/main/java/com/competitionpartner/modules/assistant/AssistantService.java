package com.competitionpartner.modules.assistant;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.mapper.AccountMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import static com.competitionpartner.modules.assistant.AssistantDtos.*;
import static com.competitionpartner.modules.assistant.AssistantLedger.error;

@Service
public class AssistantService {
    private final AssistantSettings settings;
    private final AccountMapper accounts;
    private final AssistantLedger ledger;
    private final AssistantModelClient client;
    private final AssistantKnowledge knowledge;
    private final Clock clock;
    static final String DISCLOSURE="问题及必要的近期对话将发送至DeepSeek官方处理。本站不长期保存聊天；供应商可能保留缓存等数据。请勿输入密码、联系方式、证明材料或其他敏感内容。";
    public AssistantService(AssistantSettings settings,AccountMapper accounts,AssistantLedger ledger,AssistantModelClient client,AssistantKnowledge knowledge,Clock clock){
        this.settings=settings;this.accounts=accounts;this.ledger=ledger;this.client=client;this.knowledge=knowledge;this.clock=clock;
    }
    private LocalDate today(){return clock.instant().atZone(ZoneId.of("Asia/Shanghai")).toLocalDate();}
    long adult(long user){var account=accounts.findById(user);
        if(account==null || !"ACTIVE".equals(account.getStatus()) || !"ADULT".equals(account.getAgeBand()))
            throw error(HttpStatus.FORBIDDEN,"ASSISTANT_ADULT_REQUIRED","助手仅向当前有效的成年登录账号开放");
        return account.getSecurityVersion();
    }
    public Status status(long user){
        adult(user);
        var day = today();
        var availability = settings.availability(day);
        return new Status(true, availability.ready(), availability.reason(), ledger.remaining(day),
            "ASSISTANT_EXTERNAL_V1", DISCLOSURE, availability.validUntil(), availability.expiringSoon());
    }
    public Answer ask(long user,Message input,java.util.function.BooleanSupplier sessionValid){
        long version=adult(user);
        if(!sessionValid.getAsBoolean())throw error(HttpStatus.FORBIDDEN,"ASSISTANT_CONTEXT_CHANGED","登录状态已变化，未发起调用");
        if(!settings.ready(today()))throw error(HttpStatus.SERVICE_UNAVAILABLE,"ASSISTANT_NOT_CONFIGURED","助手配置未就绪，请配置密钥及有效计价；未发起调用");
        var messages=messages(input);
        int bytes=messages.stream().mapToInt(m->m.get("content").getBytes(StandardCharsets.UTF_8).length+128).sum();
        if(bytes>AssistantSettings.INPUT_BYTES)throw error(HttpStatus.BAD_REQUEST,"ASSISTANT_CONTEXT_TOO_LONG","近期对话过长，请清空对话或缩短问题");
        // Byte-based upper estimate plus framing margin. Never treat Chinese characters as exact tokens.
        int bound=bytes*2+4096;
        String canonical=messages.stream().map(m->m.get("role")+":"+m.get("content").length()+":"+m.get("content")).collect(java.util.stream.Collectors.joining());
        String fingerprint=fingerprint(canonical+"|"+settings.model);
        var row=ledger.reserve(user,input.operationKey().toString(),fingerprint,bound,settings,clock.instant());
        AssistantModelClient.Reply reply;
        try{reply=client.complete(messages);}
        catch(RuntimeException e){ledger.settle(row,null,null,clock.instant());throw e;}
        ledger.settle(row,reply.inputTokens(),reply.outputTokens(),clock.instant());
        if(!sessionValid.getAsBoolean() || adult(user)!=version)throw error(HttpStatus.FORBIDDEN,"ASSISTANT_CONTEXT_CHANGED","登录状态已变化，本次回答不再显示；已发出的调用仍计入用量");
        if(reply.inputTokens()!=null && reply.inputTokens()>bound || reply.outputTokens()!=null && reply.outputTokens()>AssistantSettings.OUTPUT_TOKENS)
            throw error(HttpStatus.BAD_GATEWAY,"ASSISTANT_USAGE_CHANGED","上游用量超出预期，请维护者核对模型计价后再使用");
        return new Answer(input.operationKey().toString(),reply.text(),knowledge.sources(input.question()));
    }
    List<Map<String,String>> messages(Message input){
        if(input.operationKey()==null || input.question()==null || input.question().isBlank() || input.question().length()>1000 || input.history()==null || input.history().size()>12 || !input.externalProcessingConfirmed())
            throw error(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请核对问题及外部处理确认");
        var result=new ArrayList<Map<String,String>>();result.add(Map.of("role","system","content",knowledge.prompt()));
        for(int i=0;i<input.history().size();i++){
            var turn=input.history().get(i);String expected=i%2==0?"user":"assistant";
            if(turn==null || !expected.equals(turn.role()) || turn.content()==null || turn.content().isBlank() || turn.content().length()>(i%2==0?1000:6000))throw error(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","近期对话格式不正确，请清空后重试");
            result.add(Map.of("role",turn.role(),"content",turn.content()));
        }
        if(input.history().size()%2!=0)throw error(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","请等待上一条回答或清空对话");
        result.add(Map.of("role","user","content",input.question()));return result;
    }
    private static String fingerprint(String text){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));}
        catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
}
