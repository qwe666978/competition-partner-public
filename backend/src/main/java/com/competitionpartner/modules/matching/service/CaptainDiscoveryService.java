package com.competitionpartner.modules.matching.service;

import com.competitionpartner.modules.matching.mapper.CaptainDiscoveryMapper;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

/** Account-level discovery only. No scoring, trait reads, automatic invitations or membership writes. */
@Service
public class CaptainDiscoveryService {
    private final CaptainRecommendationAccess access;
    private final CaptainDiscoveryMapper candidates;
    public CaptainDiscoveryService(CaptainRecommendationAccess access,CaptainDiscoveryMapper candidates){this.access=access;this.candidates=candidates;}
    public record Item(String userId) {}
    public record Page(String teamId,String positionCode,long recruitmentVersion,List<Item> items,
                       String nextAfterId,boolean hasMore,Instant evaluatedAt,String notice) {
        public Page{items=List.copyOf(items);}
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Page read(long actor,long team,long expectedVersion,String code,Long after) {
        var context=access.require(actor,team,expectedVersion,code);
        var rows=candidates.scan(actor,context.scopeId(),after);
        var items=rows.stream().limit(20).map(id->new Item(id.toString())).toList();
        boolean more=rows.size()>20;
        return new Page(Long.toString(team),code,expectedVersion,items,more?items.get(items.size()-1).userId():null,
            more,context.evaluatedAt(),"仅列出允许被发现且接收邀请的合作对象；尚未核对岗位适配或官方参赛资格，不是推荐排名。不会自动邀请或入队。");
    }
}
