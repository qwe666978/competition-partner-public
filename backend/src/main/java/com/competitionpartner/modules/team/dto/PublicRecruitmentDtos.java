package com.competitionpartner.modules.team.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.competitionpartner.modules.matching.dto.EsportsDtos.Requirement;
import java.time.Instant;
import java.util.List;

public final class PublicRecruitmentDtos {
    private PublicRecruitmentDtos() {}
    @Schema(name="PublicRecruitmentItem")
    public record Item(String id,String scopeId,String competitionRevisionId,long recruitmentVersion,String name,String goal,
        int capacity,int memberCount,Instant recruitmentDeadline,String cooperationMode,String cityText,Instant approvedAt) {}
    @Schema(name="PublicRecruitmentPage")
    public record Page(List<Item> items,int page,int size,long total) {}
    @Schema(name="ActiveRecruitmentCompetition")
    public record ActiveCompetition(String scopeId,String title,String scopeName,String categoryCode,long teamCount) {}
    @Schema(name="PublicRecruitmentSkill")
    public record Skill(String skillId,String name,String domain,int requiredLevel,int importance,boolean hardRequired) {}
    @Schema(name="PublicRecruitmentPosition")
    public record Position(String code,String title,int targetCount,String requirementsText,List<Skill> skills,
        @JsonInclude(JsonInclude.Include.NON_NULL) Requirement esportsRequirement) {}
    @Schema(name="PublicRecruitmentDetail")
    public record Detail(Item team,String captainPositionCode,List<Position> positions,
        @JsonInclude(JsonInclude.Include.NON_NULL) GameContext gameContext) {}
    public record GameContext(String gameName,String platformName,String regionName) {}
}
