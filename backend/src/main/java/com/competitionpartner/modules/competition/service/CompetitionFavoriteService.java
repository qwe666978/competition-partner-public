package com.competitionpartner.modules.competition.service;

import com.competitionpartner.modules.competition.dto.DiscoveryDtos.*;
import com.competitionpartner.modules.competition.mapper.CompetitionFavoriteMapper;
import com.competitionpartner.modules.competition.mapper.ModerationMapper;
import com.competitionpartner.modules.user.service.AccountService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CompetitionFavoriteService {
    private final CompetitionFavoriteMapper favorites;
    private final ModerationMapper moderation;
    private final AccountService accounts;
    private final Clock clock;
    public CompetitionFavoriteService(CompetitionFavoriteMapper favorites,ModerationMapper moderation,AccountService accounts,Clock clock) {
        this.favorites=favorites; this.moderation=moderation; this.accounts=accounts; this.clock=clock;
    }
    @Transactional(readOnly=true)
    public FavoritePage list(long actor,int page,int size) {
        accounts.me(actor);
        ModerationSupport.validatePage(page,size);
        Instant now=clock.instant().truncatedTo(ChronoUnit.MICROS);
        var items=favorites.list(actor,size,((long)page-1)*size).stream().map(row -> new FavoriteItem(row.id.toString(),
            row.revisionId!=null,row.revisionId==null?null:PublishedCompetitionService.item(row,now),row.favoritedAt)).toList();
        return new FavoritePage(items,page,size,favorites.count(actor),now);
    }
    @Transactional(readOnly=true)
    public FavoriteState state(long actor,long scope) {
        accounts.me(actor);
        if (moderation.publishedDetail(scope)==null) ModerationSupport.missing();
        return new FavoriteState(Long.toString(scope),favorites.contains(actor,scope)>0);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public FavoriteState add(long actor,long scope) {
        accounts.me(actor);
        if (moderation.lockScope(scope)==null || moderation.publishedDetail(scope)==null) ModerationSupport.missing();
        favorites.add(actor,scope);
        return new FavoriteState(Long.toString(scope),true);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public FavoriteState remove(long actor,long scope) {
        accounts.me(actor);
        // Same lock order as add/review; removal never reveals whether a scope exists or is public.
        moderation.lockScope(scope);
        favorites.remove(actor,scope);
        return new FavoriteState(Long.toString(scope),false);
    }
}
