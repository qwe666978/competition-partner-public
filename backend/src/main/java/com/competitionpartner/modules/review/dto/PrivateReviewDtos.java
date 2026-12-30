package com.competitionpartner.modules.review.dto;

import com.competitionpartner.modules.team.dto.StrictConfirmationDeserializer;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class PrivateReviewDtos {
    private PrivateReviewDtos() {}
    @Schema(name="PrivateReviewScores")
    public record Scores(@JsonDeserialize(using=ScoreValue.class) Integer completion,
                         @JsonDeserialize(using=ScoreValue.class) Integer communication,
                         @JsonDeserialize(using=ScoreValue.class) Integer punctuality,
                         @JsonDeserialize(using=ScoreValue.class) Integer collaboration,
                         @JsonDeserialize(using=ScoreValue.class) Integer responsibility) {}
    @Schema(name="PrivateReviewSubmit")
    public record Submit(String policyVersion,@JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed,
                         Scores scores,@JsonDeserialize(using=TextValue.class) String explanation) {}
    @Schema(name="PrivateReviewReceipt")
    public record Receipt(boolean submitted,String policyVersion,Instant submittedAt) {}
    @Schema(name="PrivateReviewOwnView")
    public record View(String policyVersion,Instant submittedAt,Scores scores,String explanation) {}
    public static final class ScoreValue extends ValueDeserializer<Integer> {
        @Override public Integer deserialize(JsonParser p,DeserializationContext c){
            if(p.currentToken()!=JsonToken.VALUE_NUMBER_INT)return c.reportInputMismatch(Integer.class,"Expected an integer score");
            return p.getIntValue();
        }
    }
    public static final class TextValue extends ValueDeserializer<String> {
        @Override public String deserialize(JsonParser p,DeserializationContext c){
            if(p.currentToken()!=JsonToken.VALUE_STRING)return c.reportInputMismatch(String.class,"Expected text");
            return p.getString();
        }
    }
}
