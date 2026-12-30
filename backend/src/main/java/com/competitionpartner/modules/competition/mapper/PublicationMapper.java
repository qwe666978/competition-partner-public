package com.competitionpartner.modules.competition.mapper;

import com.competitionpartner.modules.competition.domain.CompetitionDraftRow;
import com.competitionpartner.modules.competition.dto.PublicationDtos.PublicationEvent;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PublicationMapper {
    String BASE="FROM competition_scopes c JOIN competition_revisions r ON r.id=c.approved_revision_id AND r.scope_id=c.id WHERE c.owner_user_id<>#{actor} ";
    @Select("SELECT c.id,r.title,c.owner_user_id,c.current_revision_id,c.approved_revision_id,c.publication_status,c.publication_version "+BASE+"ORDER BY c.id DESC LIMIT #{size} OFFSET #{offset}")
    List<CompetitionDraftRow> list(@Param("actor") long actor,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) "+BASE) long count(long actor);
    @Select("SELECT c.id,r.title,c.owner_user_id,c.current_revision_id,c.approved_revision_id,c.publication_status,c.publication_version "+BASE+"AND c.id=#{id}")
    CompetitionDraftRow row(@Param("actor") long actor,@Param("id") long id);
    @Update("UPDATE competition_scopes SET publication_status=#{status},publication_version=publication_version+1 WHERE id=#{id} AND publication_version=#{version}")
    int change(@Param("id") long id,@Param("version") long version,@Param("status") String status);
    @Insert("INSERT INTO competition_publication_events(scope_id,revision_id,actor_id,action,from_status,to_status,version,reason) VALUES(#{id},#{revision},#{actor},#{action},#{from},#{to},#{version},#{reason})")
    void event(@Param("id") long id,@Param("revision") long revision,@Param("actor") long actor,@Param("action") String action,@Param("from") String from,@Param("to") String to,@Param("version") long version,@Param("reason") String reason);
    @Select("SELECT action,from_status,to_status,version,reason,created_at FROM competition_publication_events WHERE scope_id=#{id} ORDER BY id")
    @ConstructorArgs({@Arg(column="action",javaType=String.class),@Arg(column="from_status",javaType=String.class),@Arg(column="to_status",javaType=String.class),@Arg(column="version",javaType=long.class),@Arg(column="reason",javaType=String.class),@Arg(column="created_at",javaType=Instant.class)})
    List<PublicationEvent> events(long id);
    @Select("SELECT action,from_status,to_status,version,reason,created_at FROM competition_publication_events WHERE scope_id=#{id} ORDER BY version DESC LIMIT #{size} OFFSET #{offset}")
    @ConstructorArgs({@Arg(column="action",javaType=String.class),@Arg(column="from_status",javaType=String.class),@Arg(column="to_status",javaType=String.class),@Arg(column="version",javaType=long.class),@Arg(column="reason",javaType=String.class),@Arg(column="created_at",javaType=Instant.class)})
    List<PublicationEvent> history(@Param("id") long id,@Param("size") int size,@Param("offset") long offset);
    @Select("SELECT COUNT(*) FROM competition_publication_events WHERE scope_id=#{id}")
    long historyCount(long id);
}
