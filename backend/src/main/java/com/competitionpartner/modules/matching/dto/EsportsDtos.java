package com.competitionpartner.modules.matching.dto;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.team.dto.PositionLocationDtos.IdValue;
import com.competitionpartner.modules.user.dto.PersonalLocationDtos.BooleanValue;
import com.competitionpartner.modules.user.dto.PersonalLocationDtos.VersionValue;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.annotation.JsonDeserialize;

/** 大整数编号在前端按字符串处理。段位序号从 1 开始，只在所属赛季内有意义。 */
public final class EsportsDtos {
    private EsportsDtos() {}
    public enum Kind { ROLE, SEASON }
    public enum Mode { UNKNOWN, ANY, SELECTED }
    public enum Field { GAME, PLATFORM, REGION, ROLE, RANK, TIME, GOAL, COMMUNICATION }

    public record CatalogInput(@NotNull Kind kind, @NotBlank String code, @NotBlank String name,
        @NotNull @Size(max=50) List<@NotBlank String> tiers, @NotBlank @Size(max=400) String reason) {}
    public record Change(@NotNull @Positive @JsonDeserialize(using=VersionValue.class) Long expectedVersion,
        @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean enabled, @NotBlank @Size(max=400) String reason) {}
    public record Option(String id, String code, String name, boolean enabled, long version, List<String> tiers) {}
    public record Catalog(String gameId, String gameName, boolean enabled, List<Option> roles, List<Option> seasons) {}

    public record ProfileInput(@NotNull @PositiveOrZero @JsonDeserialize(using=VersionValue.class) Long expectedVersion,
        @NotNull Mode roleMode, @NotNull @Size(max=5) @JsonDeserialize(contentUsing=IdValue.class) List<@NotNull String> roleIds,
        @JsonDeserialize(using=IdValue.class) String seasonId, @Min(1) @Max(50) @JsonDeserialize(using=VersionValue.class) Long tier,
        @NotNull @AssertTrue @JsonDeserialize(using=BooleanValue.class) Boolean confirmed) {}
    public record NamedRole(String id,String name,boolean enabled) {}
    public record Context(String gameId,String game,String platform,String regionId,String region,boolean selectable) {}
    public record Profile(Context context,long version,Mode roleMode,List<NamedRole> roles,
        String seasonId,String season,Long tier,String tierName,boolean current) {}

    public record Access(@NotNull @PositiveOrZero @JsonDeserialize(using=VersionValue.class) Long expectedSourceVersion,
        @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean use,
        @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean share) {}
    public record GrantInput(@NotNull @PositiveOrZero @JsonDeserialize(using=VersionValue.class) Long expectedVersion,
        @NotNull Map<@NotNull Field,@NotNull @Valid Access> fields,
        @NotNull @AssertTrue @JsonDeserialize(using=BooleanValue.class) Boolean confirmed) {}
    public record Grant(long sourceVersion,boolean canUse,boolean canShare,boolean use,boolean share) {}
    public record Permissions(long version,Map<Field,Grant> fields) {}

    public record RequirementInput(@NotNull @Positive @JsonDeserialize(using=VersionValue.class) Long expectedVersion,
        @NotNull Mode roleMode,@JsonDeserialize(using=IdValue.class) String roleId,
        @NotNull @JsonDeserialize(using=BooleanValue.class) Boolean requiredRole,
        @JsonDeserialize(using=IdValue.class) String seasonId,
        @Min(1) @Max(50) @JsonDeserialize(using=VersionValue.class) Long minTier,
        @Min(1) @Max(50) @JsonDeserialize(using=VersionValue.class) Long maxTier,
        @Min(1) @Max(50) @JsonDeserialize(using=VersionValue.class) Long targetTier) {}
    public record Requirement(Mode roleMode,String roleId,String role,boolean requiredRole,
        String seasonId,String season,Long minTier,Long maxTier,Long targetTier,List<String> tiers) {}
    public record Job(String code,String title,Requirement requirement) {}
    public record Draft(String teamId,long teamVersion,String reviewStatus,String lifecycle,String gameId,
        String regionName,boolean available,List<Job> jobs) {}

    public static long id(String value) {
        if (value!=null && value.matches("[1-9][0-9]{0,18}")) {
            try {return Long.parseLong(value);} catch (NumberFormatException ignored) { }
        }
        throw invalid();
    }
    public static ApiException invalid(){return new ApiException(HttpStatus.BAD_REQUEST,"ESPORTS_INVALID","请核对游戏、赛季、位置、段位及授权选项");}
    public static ApiException stale(){return new ApiException(HttpStatus.CONFLICT,"ESPORTS_CHANGED","资料或启用状态已变化，请刷新后重新确认");}
    public static ApiException unavailable(){return new ApiException(HttpStatus.NOT_FOUND,"ESPORTS_UNAVAILABLE","找不到当前可用的电竞资料");}
}
