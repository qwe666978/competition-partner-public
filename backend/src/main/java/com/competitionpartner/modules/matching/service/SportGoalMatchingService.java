package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.domain.RuleMatch.HardState;
import com.competitionpartner.modules.matching.mapper.SportGoalFeatureMapper;
import com.competitionpartner.modules.skill.SkillCatalog;
import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Internal self-to-approved-team goal feature, never a profile or score projection. */
@Service
public class SportGoalMatchingService {
    private final SportGoalFeatureMapper facts;
    public SportGoalMatchingService(SportGoalFeatureMapper facts){this.facts=facts;}

    @Transactional(propagation=Propagation.MANDATORY)
    public BigDecimal feature(long actor,long submission,HardState project){
        return feature(actor,submission,project,true);
    }
    public BigDecimal feature(long actor,long submission,HardState project,boolean allowPrivate){
        if(!allowPrivate || project!=HardState.PASS)return null;
        var team=facts.submitted(submission);
        if(!valid(team) || !facts.permitted(actor))return null;
        var personal=facts.personal(actor);
        if(!valid(personal))return null;
        return MatchingFeatures.jaccard(Set.copyOf(personal),Set.copyOf(team));
    }

    private static boolean valid(List<String> goals){
        return goals!=null && !goals.isEmpty() && goals.size()<=SkillCatalog.GOAL_CODES.size()
            && goals.stream().allMatch(g->g!=null && SkillCatalog.GOAL_CODES.contains(g))
            && goals.stream().distinct().count()==goals.size();
    }
}
