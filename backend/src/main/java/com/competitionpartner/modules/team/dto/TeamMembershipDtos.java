package com.competitionpartner.modules.team.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.JsonNode;

public final class TeamMembershipDtos {
    private TeamMembershipDtos() {}

    public enum ExitReason {
        SCHEDULE_CHANGED("可投入时间变化"), GOAL_CHANGED("合作目标变化"), OTHER("其他个人原因");
        private final String description;
        ExitReason(String description) { this.description = description; }
        public String description() { return description; }
        @JsonCreator
        public static ExitReason parse(JsonNode value) {
            if (!value.isString()) throw new IllegalArgumentException("退出原因须为有效代码");
            return valueOf(value.asText());
        }
    }

    @Schema(name="TeamMembershipLeave")
    public record Leave(@NotNull @Positive Long expectedTeamVersion, @NotNull ExitReason reasonCode) {}
    @Schema(name="TeamMembershipRemove")
    public record Remove(@NotNull @Positive Long expectedTeamVersion, @NotBlank @Size(max=800) String reason) {}
    @Schema(name="TeamMembershipReceipt")
    public record Receipt(String membershipId, String teamId, long teamVersion, String state) {}
    @Schema(name="TeamMembershipOwnItem")
    public record OwnItem(String membershipId, String teamId, String scopeId, String positionId,
        String roleSnapshot, boolean currentCaptain, String lifecycle, long teamVersion,
        String state, Instant joinedAt, Instant leftAt, String endReason) {}
    @Schema(name="TeamMembershipOwnPage")
    public record OwnPage(List<OwnItem> items, int page, int size, long total) {}
    @Schema(name="TeamMembershipMember")
    public record Member(String membershipId, String userId, String nickname, String role,
        String positionId, Instant joinedAt) {}
    @Schema(name="TeamMembershipRoster")
    public record Roster(String teamId, long teamVersion, boolean canManageMembers, List<Member> items, int page, int size, long total) {}
}
