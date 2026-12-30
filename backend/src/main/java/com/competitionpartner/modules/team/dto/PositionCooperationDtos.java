package com.competitionpartner.modules.team.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PositionCooperationDtos {
    private PositionCooperationDtos() {}
    @Schema(description="UNKNOWN未填写；ONLINE_ONLY必须线上；OFFLINE_ONLY必须线下；BOTH_REQUIRED两者都必须；EITHER任选其一。仅供后续匹配，不改变入队规则")
    public enum Mode { UNKNOWN, ONLINE_ONLY, OFFLINE_ONLY, BOTH_REQUIRED, EITHER }
    @Schema(name="PositionCooperationInput")
    public record PositionInput(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,40}") String positionCode,
                                @NotNull @JsonDeserialize(using=ModeDeserializer.class) Mode cooperationRequirement) {}
    @Schema(name="PositionCooperationDraftUpdate")
    public record Update(@NotNull @Positive Long expectedVersion,
                         @NotNull @Size(min=1,max=20) List<@NotNull @Valid PositionInput> positions) {}
    @Schema(name="PositionCooperationDraftItem")
    public record Item(String positionId,String positionCode,String title,Mode cooperationRequirement) {}
    @Schema(name="PositionCooperationDraft")
    public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,List<Item> positions) {
        public Draft { positions=List.copyOf(positions); }
    }
    /** Do not allow Jackson's numeric enum ordinals to become a user's declaration. */
    public static final class ModeDeserializer extends ValueDeserializer<Mode> {
        @Override public Mode deserialize(JsonParser parser,DeserializationContext context) {
            if(parser.currentToken()!=JsonToken.VALUE_STRING)return (Mode)context.handleUnexpectedToken(Mode.class,parser);
            String value=parser.getString();
            try{return Mode.valueOf(value);}
            catch(IllegalArgumentException e){return (Mode)context.handleWeirdStringValue(Mode.class,value,"请使用明确的合作方式状态");}
        }
    }
}
