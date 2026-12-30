package com.competitionpartner.modules.review.dto;

import com.competitionpartner.modules.team.dto.StrictConfirmationDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ReviewSharingDtos {
    private ReviewSharingDtos() {}
    public static final String POLICY="RECIPIENT_SCORES_V1";
    public static final String NOTICE="经作者单独授权展示五维；站内合作评价不代表官方参赛或获奖证明。";
    @Schema(name="ReviewScoreSharingCommand")
    public record Save(String policyVersion,@JsonDeserialize(using=VersionValue.class) Long expectedVersion,
        @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean allowScores,
        @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed) {}
    @Schema(name="ReviewScoreSharingSettings")
    public record Settings(String policyVersion,boolean allowScores,long version) {}
    @Schema(name="ReceivedReviewScores")
    public record Received(PrivateReviewDtos.Scores scores,String notice) {}
    public static final class VersionValue extends ValueDeserializer<Long> {
        @Override public Long deserialize(JsonParser p,DeserializationContext c){
            if(p.currentToken()!=JsonToken.VALUE_NUMBER_INT)return c.reportInputMismatch(Long.class,"Expected an integer version");
            return p.getLongValue();
        }
    }
}
