package com.competitionpartner.modules.governance.dto;

import com.competitionpartner.modules.team.dto.StrictConfirmationDeserializer;
import com.competitionpartner.modules.resume.dto.ExperienceDtos;
import jakarta.validation.constraints.*;
import java.time.Instant;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ReportDtos {
    private ReportDtos(){}
    public enum Kind{USER,TEAM,COMPETITION,REVIEW,PUBLIC_RESUME}
    public enum Outcome{NO_ACTION,FOLLOW_UP,INSUFFICIENT}
    public record Submit(
        @NotNull Kind kind,
        @NotBlank @Size(max=36) @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String reference,
        @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String teamId,
        @NotBlank @Size(max=2000) @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String reason,
        @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed){}
    public record Confirm(@NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed){}
    public record Decision(@NotNull Outcome outcome,
        @NotBlank @Size(max=1000) @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String explanation,
        @NotNull @AssertTrue @JsonDeserialize(using=StrictConfirmationDeserializer.class) Boolean confirmed){}
    public record Ticket(String id,Kind kind,Instant createdAt,String state){}
    public record Detail(String id,Kind kind,String reference,String teamId,String reason,Instant createdAt){}
    public record History(String id,Kind kind,String reference,String teamId,String reason,Instant createdAt,
                          String state,Outcome outcome,String explanation,Instant decidedAt){}
    public record Stats(long activeUsers,long competitions,long teams,long publishedResumes,
                        long openReports,long pendingAccounts,long pendingCompetitions,long pendingRechecks){}
    public record Event(String id,String actor,String action,Instant recordedAt){}
}
