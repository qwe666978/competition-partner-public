package com.competitionpartner.modules.team.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.List;

public final class PositionTimeDtos {
    private PositionTimeDtos() {}
    public enum SyncMode { UNKNOWN, REQUIRED, NOT_REQUIRED }

    @Schema(name="PositionTimeRequirement",description="匹配条件声明，尚未用于在线计算；不改变入队资格，不代表成员承诺")
    public record Rule(@NotNull SyncMode syncMode,
                       @Schema(types={"number","null"},minimum="0.25",maximum="168",multipleOf=0.25,description="每周共同小时；0.25小时步长，null表示未填写，不是0")
                       @DecimalMin("0.25") @DecimalMax("168") @Digits(integer=3,fraction=2) BigDecimal weeklyHours,
                       @NotNull Boolean hardMinimum) {}

    @Schema(name="PositionTimeInput")
    public record PositionInput(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,40}") String positionCode,
                                @NotNull @Valid Rule timeRequirement) {}
    @Schema(name="PositionTimeDraftUpdate")
    public record Update(@NotNull @Positive Long expectedVersion,
                         @NotNull @Size(min=1,max=20) List<@NotNull @Valid PositionInput> positions) {}
    @Schema(name="PositionTimeDraftItem")
    public record Item(String positionId,String positionCode,String title,Rule timeRequirement) {}
    @Schema(name="PositionTimeDraft")
    public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,List<Item> positions) {
        public Draft { positions=List.copyOf(positions); }
    }
}
