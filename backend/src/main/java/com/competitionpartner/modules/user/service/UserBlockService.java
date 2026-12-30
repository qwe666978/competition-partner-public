package com.competitionpartner.modules.user.service;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.user.dto.UserBlockDtos.*;
import com.competitionpartner.modules.user.mapper.UserBlockMapper;
import com.competitionpartner.modules.user.mapper.UserBlockMapper.LockedUser;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class UserBlockService {
    private final UserBlockMapper mapper;
    private final AccountService accounts;
    private final Clock clock;
    public UserBlockService(UserBlockMapper mapper,AccountService accounts,Clock clock){this.mapper=mapper;this.accounts=accounts;this.clock=clock;}
    public record Pair(LockedUser actor,LockedUser target) {}

    /** Shared interaction boundary; pair locks serialize a new request with either side blocking. */
    @Transactional(propagation=Propagation.MANDATORY)
    public Pair lockPair(long actor,long target) {
        if(actor==target)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_TARGET","不能对自己执行此操作");
        var first=mapper.lockUser(Math.min(actor,target));var second=mapper.lockUser(Math.max(actor,target));
        if(first==null || second==null)throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可处理的用户");
        var pair=new Pair(first.id()==actor?first:second,first.id()==target?first:second);
        if(!"ACTIVE".equals(pair.actor.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        return pair;
    }
    @Transactional(propagation=Propagation.MANDATORY)
    public void requireNewInteraction(Pair pair) {
        if(!"ACTIVE".equals(pair.target.status()))throw new ApiException(HttpStatus.CONFLICT,"INTERACTION_UNAVAILABLE","当前不能发起新互动");
        if(!"ADULT".equals(pair.actor.ageBand()) || !"ADULT".equals(pair.target.ageBand()))
            throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前本地验证版本尚未开放未成年人互动");
        if(mapper.between(pair.actor.id(),pair.target.id())>0)
            throw new ApiException(HttpStatus.CONFLICT,"INTERACTION_UNAVAILABLE","当前不能发起新互动");
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public State put(long actor,long target) {
        accounts.me(actor);lockPair(actor,target);
        mapper.put(actor,target,clock.instant().truncatedTo(ChronoUnit.MICROS));return new State(Long.toString(target),true);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public State remove(long actor,long target) {
        accounts.me(actor);
        var owner=mapper.lockUser(actor);
        if(owner==null || !"ACTIVE".equals(owner.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(actor==target)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_TARGET","不能对自己执行此操作");
        mapper.remove(actor,target);return new State(Long.toString(target),false);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor,int page,int size) {
        accounts.me(actor);
        if(page<1 || size<1 || size>50)throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","页码从1开始，每页1至50条");
        return new Page(mapper.list(actor,size,((long)page-1)*size),page,size,mapper.count(actor));
    }
}
