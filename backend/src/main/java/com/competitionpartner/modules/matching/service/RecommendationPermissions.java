package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.mapper.RecommendationPrivacyMapper;
import com.competitionpartner.modules.user.mapper.MatchingConsentMapper;
import java.util.*;
import org.springframework.stereotype.Service;

/** Only permission metadata is read here; a missing grant never triggers a private trait lookup. */
@Service
public class RecommendationPermissions {
    private final RecommendationPrivacyMapper privacy;private final MatchingConsentMapper general;private final RecommendationSharingService sharing;
    public RecommendationPermissions(RecommendationPrivacyMapper privacy,MatchingConsentMapper general,RecommendationSharingService sharing){this.privacy=privacy;this.general=general;this.sharing=sharing;}
    public record Policy(long viewer,boolean external,Set<String> fields) {
        public Policy{fields=Set.copyOf(fields);}
        public boolean allows(String field){return !external || fields.contains(field);}
    }
    public Policy own(long actor){return new Policy(actor,false,Set.of());}
    public Policy candidate(long viewer,long actor){
        var fields=new HashSet<String>();var c=general.read(actor);
        if(c!=null){if(c.useSkills()&&c.displaySkills())fields.add("SKILL");if(c.useCommonTime()&&c.displayCommonTime())fields.add("TIME");if(c.useGoals()&&c.displayGoals())fields.add("GOAL");if(c.usePreferences()&&c.displayPreferences())fields.add("PREFERENCE");}
        if(Boolean.TRUE.equals(privacy.cooperationShared(actor)))fields.add("COOPERATION");
        if(Boolean.TRUE.equals(privacy.locationShared(actor)))fields.add("LOCATION");
        if(Boolean.TRUE.equals(privacy.experienceShared(actor)))fields.add("EXPERIENCE");
        for(String field:sharing.effective(actor))fields.add(switch(field){case "POSITION"->"SPORT_POSITION";case "LEVEL"->"SPORT_LEVEL";case "TIME"->"SPORT_TIME";default->field;});
        return new Policy(viewer,true,fields);
    }
}
