package com.competitionpartner.modules.auth.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.auth.dto.AccountChanges.*;
import com.competitionpartner.modules.auth.mapper.*;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.Clock;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class AccountChangeService {
    private final AccountSecurityService security;
    private final AccountChangeMapper changes;
    private final RecoveryMapper locks;
    private final AccountService accounts;
    private final Clock clock;
    public AccountChangeService(AccountSecurityService security,AccountChangeMapper changes,RecoveryMapper locks,
                                AccountService accounts,Clock clock){
        this.security=security;this.changes=changes;this.locks=locks;this.accounts=accounts;this.clock=clock;
    }
    private void admin(long id){
        if(!accounts.me(id).roles().contains("ADMIN"))
            throw new ApiException(HttpStatus.FORBIDDEN,"ACCESS_DENIED","仅管理员可处理账号请求");
    }
    public List<Request> mine(long actor){accounts.me(actor);return changes.mine(actor);}
    public List<Request> inbox(long actor, String userId) {
        admin(actor);
        return changes.inbox(actor, filterId(userId));
    }
    public List<StatusAction> actions(long actor, String userId) {
        admin(actor);
        return changes.actions(filterId(userId));
    }

    // 编号只用于筛选。仅省略参数时查询全站，错误输入不能退回无筛选状态。
    private static Long filterId(String value) {
        if (value == null) return null;
        if (value.matches("[1-9][0-9]{0,18}")) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException ignored) {
                // 19 位编号仍可能超出数据库 BIGINT 的范围。
            }
        }
        throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "请输入有效的账号编号");
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Request apply(AccountPrincipal actor,Apply input){
        var user=security.confirmLocked(actor,input.currentPassword());
        var id=UUID.randomUUID().toString();
        try{
            changes.create(id,user.getId(),input.changeType(),user.getSecurityVersion(),clock.instant());
        }catch(DuplicateKeyException ex){throw conflict();}
        return changes.find(id);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void cancel(long actor,String request){
        accounts.me(actor);
        var row=changes.find(request);
        if(row==null || !row.userId().equals(Long.toString(actor))) throw missing();
        if(changes.finish(request,actor,"CANCELLED",null,clock.instant())!=1)throw conflict();
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void decide(long actor,String request,Decision input){
        admin(actor);
        var row=changes.find(request);
        if(row==null || row.userId().equals(Long.toString(actor)))throw missing();
        long owner=Long.parseLong(row.userId());
        var user=locks.lock(owner);
        var version=changes.lockPending(request);
        if(version==null || user==null || !"ACTIVE".equals(user.getStatus()) || version!=user.getSecurityVersion())
            throw conflict();
        var now=clock.instant();
        var reason=input.explanation().strip();
        if(input.accept()){
            if(changes.hasTeam(owner)) throw new ApiException(HttpStatus.CONFLICT,"CAPTAIN_ACTIVE",
                "申请人仍管理有效团队，请先完成队长交接或结束团队");
            String next=row.changeType()==Type.CLOSE?"CLOSING":"DISABLED";
            if(changes.status(owner,version,"ACTIVE",next)!=1)throw conflict();
            changes.audit(owner,actor,"ACTIVE",next,reason,request,now);
        }
        if(changes.finish(request,actor,input.accept()?"ACCEPTED":"REJECTED",reason,now)!=1) throw conflict();
    }

    /** 只恢复本流程最近一次明确停用的账号，不能恢复注销中或其他来源停用的账号。 */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void restore(long actor,String request,Decision input){
        admin(actor);
        var row=changes.find(request);
        if(row==null || row.userId().equals(Long.toString(actor)))throw missing();
        long owner=Long.parseLong(row.userId());
        var user=locks.lock(owner);
        if(!input.accept() || row.changeType()!=Type.DEACTIVATE || !"ACCEPTED".equals(row.state())
            || user==null || !"DISABLED".equals(user.getStatus()) || !"ADULT".equals(user.getAgeBand())
            || !changes.lastDeactivation(owner,request)
            || changes.status(owner,user.getSecurityVersion(),"DISABLED","ACTIVE")!=1) throw conflict();
        changes.audit(owner,actor,"DISABLED","ACTIVE",input.explanation().strip(),request,clock.instant());
    }
    private static ApiException missing(){
        return new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","找不到可处理的申请");
    }
    private static ApiException conflict(){
        return new ApiException(HttpStatus.CONFLICT,"ACCOUNT_REQUEST_CHANGED","账号或待处理申请已变化，请重新读取");
    }
}
