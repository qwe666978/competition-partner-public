package com.competitionpartner.modules.matching.service;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.MatchingPreview;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import com.competitionpartner.modules.matching.mapper.MatchingPreparationMapper;

@Service
public class MatchingPreviewService {
    private final MatchingPreparationService preparation;
    private final MatchingPreparationMapper facts;
    public MatchingPreviewService(MatchingPreparationService preparation,MatchingPreparationMapper facts){this.preparation=preparation;this.facts=facts;}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public MatchingPreview read(long actor,long team,long expectedVersion,String code) {
        var account=facts.account(actor);
        if(account==null || !"ACTIVE".equals(account.status()))throw new ApiException(HttpStatus.UNAUTHORIZED,"ACCOUNT_UNAVAILABLE","会话已失效");
        if(!"ADULT".equals(account.ageBand()))throw new ApiException(HttpStatus.FORBIDDEN,"AGE_FLOW_UNAVAILABLE","当前匹配使用仅面向成年人");
        var reference=facts.approvedReference(team);
        if(reference==null || reference.recruitmentVersion()!=expectedVersion)throw missing();
        var prepared=preparation.prepareForPreview(actor,team,reference.submissionId(),code).orElseThrow(MatchingPreviewService::missing);
        // Unknown hard facts must never become a score, coverage or a positive recommendation.
        var group=prepared.result().group();
        String message=PreviewExplanation.explain(group,prepared.result().hardChecks());
        // Even a future internal RANKED result requires a separately reviewed public score projection.
        String status=switch(group){case DOMAIN_UNSUPPORTED->"DOMAIN_UNSUPPORTED";case EXCLUDED->"EXCLUDED";default->"NEEDS_CONFIRMATION";};
        return new MatchingPreview(Long.toString(team),expectedVersion,code,prepared.evaluatedAt(),prepared.result().ruleVersion(),status,message);
    }
    private static ApiException missing(){return new ApiException(HttpStatus.NOT_FOUND,"MATCH_UNAVAILABLE","未找到当前可预览的岗位");}
}
