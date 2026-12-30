package com.competitionpartner.modules.user.dto;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
public final class UserBlockDtos {
    private UserBlockDtos() {}
    @Schema(name="UserBlockState") public record State(String targetUserId,boolean blocked) {}
    @Schema(name="UserBlockItem") public record Item(String targetUserId,Instant createdAt) {}
    @Schema(name="UserBlockPage") public record Page(List<Item> items,int page,int size,long total) {}
}
