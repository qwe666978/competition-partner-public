package com.competitionpartner.modules.review.dto;

import com.competitionpartner.modules.team.dto.StrictConfirmationDeserializer;
import com.competitionpartner.modules.resume.dto.ExperienceDtos;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ReviewFollowupDtos {
    private ReviewFollowupDtos(){}
    public enum Outcome { KEEP_RULES,HIDE_RECEIVED }
    public record Note(String id,String privateNote,boolean authorized,long version,Instant createdAt){}
    public record SharedNote(String text,Instant createdAt){}
    public record Submission(
        @NotBlank @Size(max=2000) @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String statement,
        @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean authorized,
        @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed){}
    public record Authorization(
        @NotNull @Positive @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
        @NotNull @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean authorized,
        @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed){}
    public record Confirm(@NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed){}
    public record Decision(
        @NotNull @Positive @JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
        @NotNull Outcome outcome,
        @NotBlank @Size(max=1000) @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String explanation,
        @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed){}
    public record Result(String outcome,String explanation,Instant decidedAt){}
    public record Request(String statement,boolean authorized,long version,Instant requestedAt,boolean claimed,Result result){}
    public record Own(String id,boolean closed,boolean reviewerAccess,List<Note> notes,Request secondReview){}
    public record WorkItem(String id,Instant requestedAt,boolean claimed){}
    public record Detail(String statement,Result firstDecision,List<com.competitionpartner.modules.review.mapper.ReviewStorageMapper.Score> scores,long version){}
}
