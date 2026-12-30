package com.competitionpartner.modules.competition.domain;

/** Public-approved link projection. Inherited id is the scope id, never the link id. */
public class OutboundLinkRow extends CompetitionDraftRow {
    public Long linkId;
    public String linkType;
    public String url;
    public String targetHost;
}
