package com.competitionpartner.modules.competition.dto;

import java.time.Instant;
import java.util.List;
import com.competitionpartner.modules.competition.dto.ModerationDtos.PublicItem;

public final class DiscoveryDtos {
    private DiscoveryDtos() {}

    /** Raw query parameters; only the validated Filter may reach SQL. */
    public record Search(String q,String categoryCode,String entryMode,String locationMode,String location,
                         String registrationStatus,String closesFrom,String closesBefore,String sort,String eventProgress,
                         String teamCreatable) {}
    public record Filter(String qPattern,String categoryCode,String entryMode,String locationMode,String locationPattern,
                         String registrationStatus,Instant closesFrom,Instant closesBefore,String sort,String eventProgress,
                         boolean esportsEnabled,boolean teamCreatable) {}
    public record FavoriteState(String id,boolean favorited) {}
    public record FavoriteItem(String id,boolean available,PublicItem competition,Instant favoritedAt) {}
    public record FavoritePage(List<FavoriteItem> items,int page,int size,long total,Instant evaluatedAt) {}
}
