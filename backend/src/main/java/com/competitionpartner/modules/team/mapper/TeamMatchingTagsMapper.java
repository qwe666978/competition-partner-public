package com.competitionpartner.modules.team.mapper;

import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TeamMatchingTagsMapper {
    @Select("SELECT code FROM team_matching_draft_tags WHERE team_id=#{team} AND kind=#{kind} ORDER BY code")
    List<String> draft(@Param("team") long team,@Param("kind") String kind);
    @Delete("DELETE FROM team_matching_draft_tags WHERE team_id=#{team}") void clear(long team);
    @Insert("INSERT INTO team_matching_draft_tags(team_id,kind,code) VALUES(#{team},#{kind},#{code})")
    void put(@Param("team") long team,@Param("kind") String kind,@Param("code") String code);
    @Insert("INSERT INTO team_submission_matching_tags(submission_id,team_id,kind,code) SELECT #{submission},team_id,kind,code FROM team_matching_draft_tags WHERE team_id=#{team}")
    void copy(@Param("submission") long submission,@Param("team") long team);
    @Select("SELECT code FROM team_submission_matching_tags WHERE submission_id=#{submission} AND kind=#{kind} ORDER BY code")
    List<String> submitted(@Param("submission") long submission,@Param("kind") String kind);
}
