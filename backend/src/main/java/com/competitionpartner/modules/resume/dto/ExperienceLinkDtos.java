package com.competitionpartner.modules.resume.dto;

import java.time.Instant;
import java.util.List;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ExperienceLinkDtos {
    private ExperienceLinkDtos() {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceTeamLinkChange")
    public record Change(@JsonDeserialize(using=ExperienceDtos.VersionDeserializer.class) Long expectedVersion,
                         @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String action,
                         @JsonDeserialize(using=ExperienceDtos.TextDeserializer.class) String membershipId) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceTeamLinkCandidate")
    public record Candidate(String membershipId,String teamId,String scopeId,String competitionRevisionId,String competitionTitle,String categoryCode,Instant joinedAt,Instant leftAtSnapshot) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceTeamLinkCandidates")
    public record Candidates(List<Candidate> items,long total,int page,int size) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceTeamLinkSnapshot")
    public record Link(String membershipId,String teamId,String scopeId,String competitionRevisionId,String competitionTitle,String categoryCode,Instant joinedAt,Instant leftAtSnapshot,Instant linkedAt,String sourceType) {}
    @io.swagger.v3.oas.annotations.media.Schema(name="ExperienceTeamLinkView")
    public record View(String experienceId,long version,Link association) {}
}
