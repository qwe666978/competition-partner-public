package com.competitionpartner.modules.team.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.competitionpartner.modules.matching.dto.SportCatalogDtos.BooleanValue;
import com.competitionpartner.modules.matching.dto.CityCatalogDtos.IntegerValue;
import com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.Level;
import com.competitionpartner.modules.user.dto.PersonalSportLevelDtos.IndexValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PositionSportLevelDtos {
    private PositionSportLevelDtos() {}
    @Schema(name="PositionSportLevelMode",enumAsRef=true)
    public enum Mode {
        UNKNOWN,ANY,RANGE;
        @JsonCreator public static Mode parse(JsonNode value) {
            if(!value.isString())throw new IllegalArgumentException("水平要求模式须为字符串");
            return valueOf(value.asText());
        }
    }
    @Schema(name="PositionSportLevelUpdate")
    public record Update(@NotNull @Positive @JsonDeserialize(using=IntegerValue.class) Long expectedVersion,
        @NotNull Mode mode,@NotNull @JsonDeserialize(using=BooleanValue.class) Boolean hardRequired,
        @JsonDeserialize(using=PositionLocationDtos.IdValue.class) String scaleId,
        @JsonDeserialize(using=IndexValue.class) Integer minimumIndex,
        @JsonDeserialize(using=IndexValue.class) Integer maximumIndex,
        @JsonDeserialize(using=IndexValue.class) Integer targetIndex) {}
    @Schema(name="PositionSportLevelSelection")
    public record Selection(String scaleId,String scaleCode,String scaleName,boolean scaleEnabled,
                            Level minimum,Level maximum,Level target) {}
    @Schema(name="PositionSportLevelRule")
    public record Rule(Mode mode,boolean hardRequired,TeamSportDtos.Sport sport,Selection selection) {}
    @Schema(name="PositionSportLevelDraft")
    public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,String positionId,
                        String positionCode,String title,boolean draftEnabled,Rule sportLevelRequirement) {}
    @Schema(name="PositionSportLevelAvailableScale")
    public record Scale(String id,String code,String name,java.util.List<Level> levels) {}
    @Schema(name="PositionSportLevelAvailable")
    public record Available(String teamId,long teamVersion,String positionId,String positionCode,String sportId,Scale scale) {}
}
