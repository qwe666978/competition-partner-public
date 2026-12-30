package com.competitionpartner.modules.resume.dto;

import com.competitionpartner.modules.user.dto.PersonalCooperationDtos.BooleanValue;
import com.competitionpartner.modules.user.dto.PersonalCooperationDtos.VersionValue;
import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;

public final class ExperienceMatchingSettingsDtos {
    private ExperienceMatchingSettingsDtos() {}
    public static final String POLICY = "EXPERIENCE_MATCHING_SETTINGS_V1";
    public static final long MAX_VERSION = 9007199254740991L;
    @Schema(name="ExperienceMatchingCategory")
    public enum Category {
        ACADEMIC, TECHNOLOGY, ENTREPRENEURSHIP, ARTS, SPORTS, ESPORTS, OTHER;
        @JsonCreator public static Category parse(JsonNode value) {
            if (!value.isString()) throw new IllegalArgumentException("领域必须为明确字符串");
            return valueOf(value.asText());
        }
    }
    @Schema(name="ExperienceMatchingCountState")
    public enum State { UNDECLARED, DECLARED_ZERO, SELF_REPORTED }
    @Schema(name="ExperienceMatchingSettingsUpdate")
    public record Update(String policyVersion,
        @JsonDeserialize(using=VersionValue.class) Long expectedVersion,
        @JsonDeserialize(using=BooleanValue.class) Boolean useForMatching,
        @JsonDeserialize(using=BooleanValue.class) Boolean displaySummary,
        List<Category> zeroExperienceDomains,
        @JsonDeserialize(using=BooleanValue.class) Boolean confirmed) {}
    @Schema(name="ExperienceMatchingDomainState",description="仅本人可读的自述计数；未知为null，不表示官方参赛或材料核验")
    public record DomainState(Category categoryCode, State state, Long count) {}
    @Schema(name="ExperienceMatchingSettings")
    public record View(String policyVersion, long version, boolean useForMatching,
                       boolean displaySummary, List<DomainState> domains) {}
    @Schema(name="ExperienceMatchingSettingsReceipt",description="固定历史回执，不代表当前授权或当前计数")
    public record Receipt(String policyVersion, long version, boolean useForMatching,
                          boolean displaySummary, List<Category> zeroExperienceDomains) {}
}
