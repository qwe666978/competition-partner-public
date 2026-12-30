package com.competitionpartner.modules.competition.mapper;

import com.competitionpartner.modules.competition.domain.OutboundLinkRow;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface OutboundLinkMapper {
    String PUBLIC_LINK="""
        SELECT l.id AS link_id,c.id,r.id AS revision_id,l.link_type,l.url,l.target_host,
          r.registration_suspension,r.source_verified_at,r.registration_opens_at,r.registration_closes_at
        FROM competition_links l JOIN competition_revisions r ON r.id=l.revision_id
        JOIN competition_scopes c ON c.id=r.scope_id AND c.approved_revision_id=r.id
        WHERE c.publication_status='PUBLISHED' AND r.review_status='APPROVED'
        """;
    @Select(PUBLIC_LINK+" AND l.id=#{id}")
    OutboundLinkRow find(long id);
    @Select(PUBLIC_LINK+" AND c.id=#{scope} AND r.id=#{revision} ORDER BY l.link_type,l.id")
    List<OutboundLinkRow> summaries(@Param("scope") long scope,@Param("revision") long revision);
}
