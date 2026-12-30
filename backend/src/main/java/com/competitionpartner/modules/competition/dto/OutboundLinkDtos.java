package com.competitionpartner.modules.competition.dto;

import java.time.Instant;

public final class OutboundLinkDtos {
    private OutboundLinkDtos() {}
    public record Summary(String id,String type,String asciiHost,String unicodeHost,String url) {}
    public record Target(String id,String scopeId,String revisionId,String type,String url,
                         String asciiHost,String unicodeHost,Instant sourceVerifiedAt,
                         String registrationStatus,Instant evaluatedAt) {}
}
