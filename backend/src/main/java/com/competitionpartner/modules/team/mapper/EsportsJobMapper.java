package com.competitionpartner.modules.team.mapper;

import com.competitionpartner.modules.matching.dto.EsportsDtos.*;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface EsportsJobMapper {
    @Select("""
        SELECT g.name game_name,p.name platform_name,r.name region_name FROM team_submission_games g
        LEFT JOIN team_submission_game_platforms p ON p.submission_id=g.submission_id AND p.game_id=g.game_id
        LEFT JOIN team_submission_game_regions r ON r.submission_id=g.submission_id AND r.platform_id=p.platform_id
        WHERE g.submission_id=#{submission}
        """)
    com.competitionpartner.modules.team.dto.PublicRecruitmentDtos.GameContext publicContext(long submission);
    record Rule(long gameId,long regionId,Mode roleMode,Long playRoleId,boolean requiredRole,
                Long seasonId,Long minTier,Long maxTier,Long targetTier) {}
    String COLS="game_id,region_id,role_mode,play_role_id,required_role,season_id,min_tier,max_tier,target_tier";
    @Select("SELECT "+COLS+" FROM team_esports_requirements WHERE position_id=#{position}")
    Rule draft(long position);
    @Select("SELECT "+COLS+" FROM team_submission_esports WHERE submission_id=#{submission} AND position_id=#{position}")
    Rule submitted(long submission,long position);
    @Select("SELECT "+COLS+" FROM team_submission_esports WHERE submission_id=#{submission}")
    List<Rule> snapshots(long submission);
    @Select("""
        SELECT p.id FROM team_positions p JOIN team_esports_requirements e ON p.id=e.position_id
        WHERE p.team_id=#{team} AND p.retired_at IS NULL AND (#{includeOmitted} OR p.draft_enabled)
        """)
    List<Long> configured(long team,boolean includeOmitted);
    @Delete("DELETE FROM team_esports_requirements WHERE team_id=#{team} AND position_id=#{position}")
    void clear(long team,long position);
    @Insert("INSERT INTO team_esports_requirements(team_id,position_id,"+COLS+") VALUES(#{team},#{position},"+
        "#{r.gameId},#{r.regionId},#{r.roleMode},#{r.playRoleId},#{r.requiredRole},#{r.seasonId},#{r.minTier},#{r.maxTier},#{r.targetTier})")
    void insert(long team,long position,Rule r);
    @Insert("""
        INSERT INTO team_submission_esports(submission_id,position_id,game_id,region_id,role_mode,
               play_role_id,required_role,season_id,min_tier,max_tier,target_tier)
        SELECT p.submission_id,p.position_id,d.game_id,d.region_id,d.role_mode,d.play_role_id,
               d.required_role,d.season_id,d.min_tier,d.max_tier,d.target_tier
        FROM team_submission_positions p JOIN team_esports_requirements d ON d.position_id=p.position_id
        WHERE p.submission_id=#{submission} AND d.team_id=#{team}
        """)
    int copy(long submission,long team);
}
