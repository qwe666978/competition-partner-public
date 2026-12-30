package com.competitionpartner.modules.assistant;

import com.competitionpartner.common.ApiException;
import java.math.*;
import java.time.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** Only short admission/settlement transactions. Never hold a SQL lock during HTTP. */
@Service
public class AssistantLedger {
    private final AssistantMapper mapper;
    private final TransactionTemplate tx;
    public AssistantLedger(AssistantMapper mapper,PlatformTransactionManager manager){this.mapper=mapper;tx=new TransactionTemplate(manager);}
    public AssistantMapper.Request reserve(long user,String key,String fingerprint,int inputBound,AssistantSettings settings,Instant now) {
        return tx.execute(status->{
            mapper.lock();mapper.expire(now);
            var old=mapper.find(key);
            if(old!=null){
                if(old.userId()!=user || !old.fingerprint().equals(fingerprint))throw error(HttpStatus.CONFLICT,"ASSISTANT_KEY_CONFLICT","操作键已使用，请勿更换内容重复提交");
                throw error(HttpStatus.CONFLICT,"ASSISTANT_ALREADY_SENT","此问题已经提交，未再次调用。临时回答无法从服务器恢复；如需重新提问请明确新建请求。");
            }
            if(mapper.activeUser(user,now)>0 || mapper.active(now)>=2)throw error(HttpStatus.TOO_MANY_REQUESTS,"ASSISTANT_BUSY","助手正在处理问题，请稍后再试");
            if(mapper.recent(user,now.minusSeconds(60))>=5)throw error(HttpStatus.TOO_MANY_REQUESTS,"ASSISTANT_RATE_LIMIT","每分钟最多提问5次，请稍后再试");
            LocalDate day=now.atZone(ZoneId.of("Asia/Shanghai")).toLocalDate();
            long charge=cost(inputBound,AssistantSettings.OUTPUT_TOKENS,settings.inputRate,settings.outputRate);
            if(charge>AssistantSettings.DAILY_MICROS-mapper.used(day))throw error(HttpStatus.TOO_MANY_REQUESTS,"ASSISTANT_BUDGET","今日助手预算不足，原网站功能仍可正常使用");
            var row=new AssistantMapper.Request(key,user,fingerprint,day,charge,"PENDING",settings.model,settings.inputRate,settings.outputRate,null,null,now,now.plusSeconds(AssistantSettings.TIMEOUT_SECONDS+30),null);
            mapper.insert(row);return row;
        });
    }
    public void settle(AssistantMapper.Request row,Long input,Long output,Instant now){
        tx.executeWithoutResult(status->{
            mapper.lock();
            boolean known=input!=null&&output!=null&&input>0&&output>0;
            // Unknown usage keeps the entire reservation, even after restart.
            long charge=known?cost(input,output,row.inputRate(),row.outputRate()):row.chargeMicros();
            mapper.settle(row.operationKey(),known?"COMPLETED":"UNKNOWN",charge,known?input:null,known?output:null,now);
        });
    }
    public long remaining(LocalDate day){return Math.max(0,AssistantSettings.DAILY_MICROS-mapper.used(day));}
    static long cost(long input,long output,BigDecimal inputRate,BigDecimal outputRate){
        return inputRate.multiply(BigDecimal.valueOf(input)).add(outputRate.multiply(BigDecimal.valueOf(output))).setScale(0,RoundingMode.CEILING).longValueExact();
    }
    static ApiException error(HttpStatus status,String code,String message){return new ApiException(status,code,message);}
}
