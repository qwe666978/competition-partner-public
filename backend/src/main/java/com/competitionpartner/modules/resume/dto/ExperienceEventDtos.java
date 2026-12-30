package com.competitionpartner.modules.resume.dto;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;
public final class ExperienceEventDtos {
    private ExperienceEventDtos() {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceEventChange")
    public record Change(@JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
                         @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String action,
                         @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String scopeId,
                         @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String expectedCompetitionRevisionId) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceEventCandidate")
    public record Candidate(String scopeId,String competitionRevisionId,String competitionTitle,String categoryCode,String editionName,String scopeName) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceEventCandidates")
    public record Candidates(List<Candidate> items,long total,int page,int size) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceEventReference")
    public record Reference(String scopeId,String competitionRevisionId,String competitionTitle,String categoryCode,String editionName,String scopeName,Instant linkedAt,String referenceType) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceEventView")
    public record View(String experienceId,long version,Reference association) {}
}
