package com.competitionpartner.modules.team.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

public final class CaptainApplicationDtos {
    private CaptainApplicationDtos() {}
    @Schema(name="CaptainApplicationSummary")
    public record Summary(String id,String teamId,long recruitmentVersion,String positionCode,String positionTitle,
        String state,long version,Instant createdAt,Instant expiresAt,boolean deadlinePassed,Instant closedAt) {}
    @Schema(name="CaptainApplicationDetail")
    public record Detail(Summary application,String message,String closeReason,boolean recruitmentCurrent) {}
    @Schema(name="CaptainApplicationPage")
    public record Page(List<Summary> items,int page,int size,long total) {}
}
