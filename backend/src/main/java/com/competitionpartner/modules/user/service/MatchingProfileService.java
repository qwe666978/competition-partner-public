package com.competitionpartner.modules.user.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.skill.SkillCatalog;
import com.competitionpartner.modules.user.dto.*;
import com.competitionpartner.modules.user.mapper.MatchingProfileMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MatchingProfileService {
    private final AccountService accounts;
    private final MatchingProfileMapper mapper;
    private final SkillCatalog catalog;
    public MatchingProfileService(AccountService accounts,MatchingProfileMapper mapper,SkillCatalog catalog) {
        this.accounts=accounts; this.mapper=mapper; this.catalog=catalog;
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public MatchingProfileResponse get(long userId) {
        accounts.me(userId);
        return snapshot(userId);
    }
    @Transactional
    public MatchingProfileResponse update(long userId,MatchingProfileUpdate update) {
        accounts.me(userId);
        var enabledIds=catalog.options().skills().stream().map(SkillCatalog.Skill::id).collect(java.util.stream.Collectors.toSet());
        MatchingProfileValidation.validate(update,enabledIds);
        // This conditional UPDATE serializes writers before any child-table deletion.
        if (mapper.updateRoot(userId,update)!=1) throw new ApiException(HttpStatus.CONFLICT,"MATCH_PROFILE_VERSION_CONFLICT","组队资料已更新，请重新读取后再编辑");
        mapper.clearSkills(userId); mapper.clearTags(userId); mapper.clearAvailability(userId);
        for (var skill:update.skills()) mapper.insertSkill(userId,Long.parseLong(skill.skillId()),skill.level());
        for (String goal:update.goals()) mapper.insertTag(userId,"GOAL",goal);
        for (String preference:update.cooperationPreferences()) mapper.insertTag(userId,"COOPERATION",preference);
        for (var slot:update.availability()) mapper.insertAvailability(userId,slot);
        return snapshot(userId);
    }
    private MatchingProfileResponse snapshot(long userId) {
        var root=mapper.root(userId);
        if (root==null) throw new IllegalStateException("Matching profile missing after migration");
        return new MatchingProfileResponse(root.version(),root.timeZone(),root.cooperationMode(),mapper.tags(userId,"GOAL"),
            mapper.tags(userId,"COOPERATION"),mapper.skills(userId),mapper.availability(userId));
    }
}
