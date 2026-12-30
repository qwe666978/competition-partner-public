package com.competitionpartner.modules.auth.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.auth.dto.RecoveryDtos.*;
import com.competitionpartner.modules.auth.mapper.RecoveryMapper;
import com.competitionpartner.modules.user.domain.AccountRow;
import com.competitionpartner.modules.user.mapper.AccountMapper;
import com.competitionpartner.modules.user.service.AccountService;
import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AccountRecoveryService {
    private final RecoveryMapper data;
    private final AccountMapper accounts;
    private final PasswordEncoder passwords;
    private final AccountSecurityService security;
    private final Clock clock;
    private final RecoveryMail mail;
    private final TransactionTemplate transactions;
    private final SecureRandom random=new SecureRandom();
    private final ExecutorService sends=new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(16),r->{var t=new Thread(r,"account-mail");t.setDaemon(true);return t;});

    public AccountRecoveryService(RecoveryMapper data,AccountMapper accounts,PasswordEncoder passwords,
          AccountSecurityService security,Clock clock,RecoveryMail mail,TransactionTemplate transactions) {
        this.data=data;this.accounts=accounts;this.passwords=passwords;this.security=security;
        this.clock=clock;this.mail=mail;this.transactions=transactions;
    }
    @PreDestroy void stop(){sends.shutdownNow();}
    private Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}
    public Capabilities capabilities(){return new Capabilities(mail.enabled());}
    public Status status(AccountPrincipal actor){
        long id=Long.parseLong(actor.getUsername());
        var row=accounts.findById(id);
        var token=data.token(id,"OFFLINE");
        return new Status(mail.enabled(),row.getEmailVerifiedAt()!=null,current(row,token)?token.expiresAt():null);
    }
    private boolean current(AccountRow row,RecoveryMapper.Token token){
        return row!=null && "ACTIVE".equals(row.getStatus()) && token!=null && token.consumedAt()==null
            && row.getSecurityVersion()==token.securityVersion() && now().isBefore(token.expiresAt());
    }

    @Transactional
    public Issued generate(AccountPrincipal actor,Confirm input) {
        var row=security.confirmLocked(actor,input.currentPassword());
        return issue(row,"OFFLINE",Duration.ofDays(365));
    }

    private Issued issue(AccountRow row,String purpose,Duration lifetime) {
        byte[] bytes=new byte["OFFLINE".equals(purpose)?24:16];
        random.nextBytes(bytes);
        String code=HexFormat.of().withUpperCase().formatHex(bytes);
        var issued=now();
        var expires=issued.plus(lifetime);
        data.replace(row.getId(),purpose,digest(code),row.getSecurityVersion(),issued,expires);
        return new Issued(code,expires);
    }

    private static byte[] digest(String code) {
        String normalized=code.strip().replace("-","").replace(" ","").toUpperCase(Locale.ROOT);
        try {return MessageDigest.getInstance("SHA-256").digest(normalized.getBytes(StandardCharsets.UTF_8));}
        catch(NoSuchAlgorithmException ex){throw new IllegalStateException("摘要算法不可用");}
    }
    private static ApiException invalid(){
        return new ApiException(HttpStatus.BAD_REQUEST,"RECOVERY_INVALID","信息不匹配，或凭据已失效。请核对邮箱及恢复方式。");
    }
    private void requireMail(){
        if(!mail.enabled())throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"MAIL_UNAVAILABLE","本机未配置邮件服务，请使用已保存的恢复码");
    }

    /** 申请邮件与投递分开，公共请求不因账号是否存在而返回不同状态或等待邮件网络。 */
    public void requestReset(Address input){
        requireMail();
        String address=AccountService.normalizeEmail(input.email());
        try {
            sends.execute(()->{
                try {
                    var delivery=transactions.execute(tx->prepare(data.lockEmail(address),"RESET"));
                    if(delivery!=null) send(delivery);
                } catch(RuntimeException ignored) {
                    // 查询或投递异常不泄露私密字段，用户可在冷却时间后重试。
                }
            });
        } catch(RejectedExecutionException ex) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,"MAIL_BUSY","邮件队列繁忙，请稍后重试");
        }
    }
    private record Delivery(long id,long version,String address,String purpose,String code) {}
    private Delivery prepare(AccountRow row,String purpose){
        if(row==null || !"ACTIVE".equals(row.getStatus()))return null;
        if("RESET".equals(purpose)!=(row.getEmailVerifiedAt()!=null)) return null;
        var last=data.token(row.getId(),purpose);
        if(current(row,last) && now().isBefore(last.issuedAt().plusSeconds(60)))return null;
        var token=issue(row,purpose,Duration.ofMinutes(10));
        return new Delivery(row.getId(),row.getSecurityVersion(),row.getEmailNormalized(),purpose,token.code());
    }
    /** 先提交短事务，再联系固定邮件服务。投递失败仅作废这一份凭据。 */
    private boolean send(Delivery item){
        if(mail.deliver(item.address(),item.code(),"VERIFY".equals(item.purpose())))return true;
        data.consume(item.id(),item.purpose(),item.version(),digest(item.code()),now());
        return false;
    }

    public void requestVerification(AccountPrincipal actor,Confirm input){
        requireMail();
        var item=transactions.execute(tx->prepare(security.confirmLocked(actor,input.currentPassword()),"VERIFY"));
        if(item==null) throw new ApiException(HttpStatus.CONFLICT,"VERIFY_NOT_NEEDED","邮箱已验证或刚刚发送过，请稍后再试");
        if(!send(item)) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,"MAIL_FAILED","发送未成功，请核对本机邮件服务");
    }
    private void consume(AccountRow row,String purpose,String code){
        var candidate=digest(code);
        if(row==null || !"ACTIVE".equals(row.getStatus())
            || data.consume(row.getId(),purpose,row.getSecurityVersion(),candidate,now())!=1) throw invalid();
    }
    @Transactional
    public void verify(AccountPrincipal actor,Proof input){
        requireMail();
        var row=data.lock(Long.parseLong(actor.getUsername()));
        if(row==null || row.getSecurityVersion()!=actor.getSecurityVersion())throw invalid();
        consume(row,"VERIFY",input.code());
        if(data.verify(row.getId(),now())!=1)throw invalid();
    }

    @Transactional
    public void reset(Reset input){
        PasswordPolicy.validate(input.newPassword());
        if(input.method()==Method.RESET) requireMail();
        var row=data.lockEmail(AccountService.normalizeEmail(input.email()));
        if(input.method()==Method.RESET && (row==null || row.getEmailVerifiedAt()==null))throw invalid();
        consume(row,input.method().name(),input.code());
        if(passwords.matches(input.newPassword(),row.getPasswordHash()))
            throw new ApiException(HttpStatus.BAD_REQUEST,"SAME_PASSWORD","新密码不能与原密码相同");
        if(accounts.changePassword(row.getId(),row.getSecurityVersion(),passwords.encode(input.newPassword()))!=1)throw invalid();
        data.cancelPending(row.getId(),now());
    }
}
