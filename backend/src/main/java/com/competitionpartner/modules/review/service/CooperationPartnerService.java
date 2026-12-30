package com.competitionpartner.modules.review.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.review.dto.CooperationPartnerDtos.*;
import com.competitionpartner.modules.review.mapper.CooperationPartnerMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class CooperationPartnerService {
    private final CooperationPartnerMapper mapper;
    private final AccountService accounts;
    private final Clock clock;
    public CooperationPartnerService(CooperationPartnerMapper mapper,AccountService accounts,Clock clock){this.mapper=mapper;this.accounts=accounts;this.clock=clock;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Directory directory(long actor, int page, int size) {
        accounts.me(actor);
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var items = mapper.directory(actor, now, size, (long) (page - 1) * size).stream()
                .map(pair -> new Pair(Long.toString(pair.teamId()), Long.toString(pair.userId()))).toList();
        return new Directory(items, mapper.directoryCount(actor, now), page, size);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor,long team,int page,int size){
        accounts.me(actor);
        if(mapper.participant(actor,team)==0)throw new ApiException(HttpStatus.NOT_FOUND,"NOT_FOUND","未找到可访问的合作对象记录");
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        var items=mapper.list(actor,team,now,size,(long)(page-1)*size).stream().map(id->new Item(id.toString())).toList();
        return new Page(items,mapper.count(actor,team,now),page,size);
    }
}
