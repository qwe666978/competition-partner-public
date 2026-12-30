package com.competitionpartner.modules.review.dto;

import java.util.List;
import io.swagger.v3.oas.annotations.media.Schema;

public final class CooperationPartnerDtos {
    private CooperationPartnerDtos() {}
    @Schema(name="CooperationPartnerItem") public record Item(String userId) {}
    @Schema(name="CooperationPartnerPage") public record Page(List<Item> items,long total,int page,int size) {}
    public record Pair(String teamId, String userId) {}
    public record Directory(List<Pair> items, long total, int page, int size) {}
}
