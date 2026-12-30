package com.competitionpartner.modules.team.dto;

import com.competitionpartner.modules.matching.dto.SportCatalogDtos.BooleanValue;
import com.competitionpartner.modules.matching.dto.CityCatalogDtos.IntegerValue;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PositionSportDtos {
    private PositionSportDtos() {}
    @Schema(name="PositionSportMode") public enum Mode { UNKNOWN,ANY,SELECTED }
    @Schema(name="PositionSportUpdate")
    public record Update(@NotNull @Positive @JsonDeserialize(using=IntegerValue.class) Long expectedVersion,
        @NotNull @JsonDeserialize(using=ModeValue.class) Mode mode,
        @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean hardRequired,
        @NotNull @Size(max=5) @JsonDeserialize(contentUsing=PositionLocationDtos.IdValue.class)
        List<@NotNull @Pattern(regexp="[1-9][0-9]{0,18}") String> sportPositionIds) {}
    @Schema(name="PositionSportItem") public record SportPosition(String id,String code,String name,boolean enabled) {}
    @Schema(name="PositionSportRule")
    public record Rule(Mode mode,boolean hardRequired,TeamSportDtos.Sport sport,List<SportPosition> positions) {
        public Rule {positions=List.copyOf(positions);}
    }
    @Schema(name="PositionSportDraft")
    public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,String positionId,
        String positionCode,String title,boolean draftEnabled,Rule sportPositionRequirement) {}
    public static final class ModeValue extends ValueDeserializer<Mode> {
        @Override public Mode deserialize(JsonParser p,DeserializationContext c){
            if(p.currentToken()!=JsonToken.VALUE_STRING)return c.reportInputMismatch(Mode.class,"Expected sport position mode");
            try{return Mode.valueOf(p.getString());}catch(IllegalArgumentException e){return c.reportInputMismatch(Mode.class,"Unknown sport position mode");}
        }
    }
}
