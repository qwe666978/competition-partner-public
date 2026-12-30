package com.competitionpartner.modules.matching.dto;

import java.time.Instant;
import io.swagger.v3.oas.annotations.media.Schema;

/** Deliberate allowlist. Never serialize PreparedMatch, its parts or member versions. */
@Schema(name="MatchingPositionPreview")
public record MatchingPreview(String teamId,long recruitmentVersion,String positionCode,Instant evaluatedAt,
        String ruleVersion,String status,String message) {}
