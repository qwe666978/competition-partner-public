package com.competitionpartner.modules.team.mapper;

import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface TeamSourceMigrationMapper {
    @Update("""
        UPDATE teams SET working_revision_id=#{target},
          recruitment_edit_base_id=COALESCE(approved_submission_id,recruitment_edit_base_id),
          approved_submission_id=NULL,version=version+1
        WHERE id=#{team} AND version=#{version} AND lifecycle='ACTIVE'
          AND COALESCE(working_revision_id,creation_revision_id)=#{source}
        """)
    int migrate(@Param("team") long team,@Param("version") long version,
        @Param("source") long source,@Param("target") long target);

    class Event {
        public Long id;
        public long team,scope,actor,source,target,version;
        public String reason;
        public Instant now;
    }
    @Insert("""
        INSERT INTO team_source_migrations(team_id,scope_id,actor_id,from_revision_id,to_revision_id,
          team_version,reason,eligibility_acknowledged,confirmed,created_at)
        VALUES(#{team},#{scope},#{actor},#{source},#{target},#{version},#{reason},TRUE,TRUE,#{now})
        """)
    @Options(useGeneratedKeys=true,keyProperty="id")
    void event(Event event);

    @Select("SELECT user_id FROM active_memberships WHERE team_id=#{team} ORDER BY user_id")
    List<Long> recipients(long team);
}
