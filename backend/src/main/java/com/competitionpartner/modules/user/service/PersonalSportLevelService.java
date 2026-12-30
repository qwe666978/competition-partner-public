package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.Level;
import com.competitionpartner.modules.matching.mapper.SportCatalogMapper;
import com.competitionpartner.modules.matching.mapper.SportLevelScaleMapper;
import com.competitionpartner.modules.user.dto.PersonalSportDtos;
import com.competitionpartner.modules.user.dto.PersonalSportLevelDtos.*;
import com.competitionpartner.modules.user.mapper.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class PersonalSportLevelService {
    private final AccountService accounts;
    private final UserBlockMapper users;
    private final PersonalSportLevelMapper preferences;
    private final PersonalSportPositionMapper contexts;
    private final SportCatalogMapper sports;
    private final SportLevelScaleMapper scales;
    private final Clock clock;
    public PersonalSportLevelService(AccountService accounts, UserBlockMapper users,
            PersonalSportLevelMapper preferences, PersonalSportPositionMapper contexts,
            SportCatalogMapper sports, SportLevelScaleMapper scales, Clock clock) {
        this.accounts=accounts; this.users=users; this.preferences=preferences;
        this.contexts=contexts; this.sports=sports; this.scales=scales; this.clock=clock;
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Page list(long actor, int page) {
        accounts.me(actor);
        if (page<1) throw invalid();
        return new Page(preferences.contexts(actor,((long)page-1)*20).stream()
                .map(sport->view(actor,sport)).toList(),page,20,preferences.contextCount(actor));
    }
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Preference read(long actor, long sport) {
        accounts.me(actor); requireOwnContext(actor,sport); return view(actor,sport);
    }
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Available available(long actor, long sport) {
        accounts.me(actor);
        var parent=sports.find(sport);
        if (!contexts.sportSelected(actor,sport) || parent==null || !parent.enabled) throw missing();
        Long id=scales.active(sport);
        if (id==null) return new Available(Long.toString(sport),null);
        var scale=scales.find(sport,id);
        var levels=completeLevels(scale.id,scale.levelCount);
        return new Available(Long.toString(sport),new Scale(scale.id.toString(),scale.code,scale.name,levels));
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Preference save(long actor, long sport, Update input) {
        // Same account lock as parent sport selection: removal and level saves serialize.
        if (users.lockUser(actor)==null)
            throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","账号不可用");
        accounts.me(actor); requireOwnContext(actor,sport);
        Long scale=validate(input);
        var current=preferences.find(actor,sport);
        long version=current==null?0:current.version();
        if (version==Long.MAX_VALUE || version!=input.expectedVersion()) throw changed();
        if (input.mode()==Mode.SELECTED) {
            if (!contexts.sportSelected(actor,sport)) throw unavailable();
            var parent=sports.selectionLock(sport);
            if (parent==null || !parent.enabled) throw unavailable();
            var selected=preferences.selectionLock(sport,scale);
            if (selected==null || !selected.enabled()) throw unavailable();
            var levels=completeLevels(scale,selected.levelCount());
            if (input.levelIndex()>=levels.size()) throw unavailable();
        }
        var now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        int count=current==null ? preferences.insert(actor,sport,input.mode(),scale,input.levelIndex(),now)
                : preferences.update(actor,sport,version,input.mode(),scale,input.levelIndex(),now);
        if (count!=1) throw changed();
        return view(actor,sport);
    }

    public static Long validate(Update input) {
        if (input==null || input.expectedVersion()==null || input.expectedVersion()<0
                || input.mode()==null || !Boolean.TRUE.equals(input.confirmed())) throw invalid();
        if (input.mode()==Mode.UNKNOWN) {
            if (input.scaleId()!=null || input.levelIndex()!=null) throw invalid();
            return null;
        }
        try {
            if (input.scaleId()==null || !input.scaleId().matches("[1-9][0-9]{0,18}")
                    || input.levelIndex()==null || input.levelIndex()<0 || input.levelIndex()>19) throw invalid();
            return Long.parseLong(input.scaleId());
        } catch (NumberFormatException e) { throw invalid(); }
    }
    private List<Level> completeLevels(long scale, int count) {
        var levels=scales.levels(scale);
        if (count<2 || count>20 || levels.size()!=count) throw unavailable();
        for (int i=0;i<count;i++) if (levels.get(i).index()!=i) throw unavailable();
        return levels;
    }
    private void requireOwnContext(long actor, long sport) {
        if (preferences.find(actor,sport)==null && !contexts.sportSelected(actor,sport)) throw missing();
    }
    private Preference view(long actor, long sport) {
        var row=preferences.find(actor,sport);
        var parent=sports.find(sport);
        if (parent==null) throw missing();
        var item=new PersonalSportDtos.Sport(parent.id.toString(),parent.code,parent.name,parent.enabled);
        Choice choice=null;
        if (row!=null && row.mode()==Mode.SELECTED) {
            var scale=scales.find(sport,row.scaleId());
            var level=scales.levels(row.scaleId()).stream().filter(l->l.index()==row.levelIndex()).findFirst().orElseThrow();
            choice=new Choice(scale.id.toString(),scale.code,scale.name,scale.enabled,level);
        }
        return new Preference(row==null?0:row.version(),row==null?Mode.UNKNOWN:row.mode(),item,
                contexts.sportSelected(actor,sport),choice);
    }
    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST,"SPORT_LEVEL_INVALID","请明确确认未填写，或选择量表版本与其中一个等级");
    }
    private static ApiException missing() {
        return new ApiException(HttpStatus.NOT_FOUND,"SPORT_LEVEL_NOT_FOUND","未找到本人可访问的运动水平或可选量表");
    }
    private static ApiException changed() {
        return new ApiException(HttpStatus.CONFLICT,"SPORT_LEVEL_CHANGED","本人运动水平已变化，请重新读取核对");
    }
    private static ApiException unavailable() {
        return new ApiException(HttpStatus.CONFLICT,"SPORT_LEVEL_UNAVAILABLE","运动项目或量表等级已不可选，请核对或清空");
    }
}
