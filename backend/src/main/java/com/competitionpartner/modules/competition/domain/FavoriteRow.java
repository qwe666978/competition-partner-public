package com.competitionpartner.modules.competition.domain;

import java.time.Instant;

/** Private favorite reference plus an optional approved public projection. */
public class FavoriteRow extends CompetitionDraftRow {
    public Instant favoritedAt;
}
