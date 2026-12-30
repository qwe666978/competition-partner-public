package com.competitionpartner.modules.matching.service;

import static com.competitionpartner.modules.matching.service.MatchingSetupService.State.*;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.common.features.EsportsAvailability;
import com.competitionpartner.modules.matching.dto.EsportsDtos.Field;
import com.competitionpartner.modules.matching.mapper.MatchingSetupMapper;
import com.competitionpartner.modules.matching.mapper.MatchingSetupMapper.*;
import com.competitionpartner.modules.resume.dto.ExperienceMatchingSettingsDtos;
import com.competitionpartner.modules.resume.service.ExperienceMatchingSettingsService;
import com.competitionpartner.modules.user.service.AccountService;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MatchingSetupService {
    public enum State {
        EMPTY, FILLED, SOME_SAVED, PARTIAL, NONE, NO_VENUE, CHECK, SEE_SAVED,
        UNDECLARED, PARTIAL_DECLARATION, DECLARED, SELECT_REGION, CHECK_REGION
    }
    @Schema(name = "MatchingSetupCheck")
    public record Check(String field, State state, boolean useForMatching, boolean requiresBaseConsent) {}
    @Schema(name = "MatchingSetupSummary")
    public record Summary(String area, List<Check> checks) {}

    private final AccountService accounts;
    private final MatchingSetupMapper mapper;
    private final ExperienceMatchingSettingsService experiences;
    private final EsportsAvailability esports;
    private final EsportsPermissionService permissions;

    public MatchingSetupService(AccountService accounts, MatchingSetupMapper mapper,
            ExperienceMatchingSettingsService experiences, EsportsAvailability esports,
            EsportsPermissionService permissions) {
        this.accounts = accounts;
        this.mapper = mapper;
        this.experiences = experiences;
        this.esports = esports;
        this.permissions = permissions;
    }

    /** 状态供本人核对，不能据此认定某个岗位符合，也不向他人授权。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Summary read(long actor, String area) {
        if (!Set.of("general", "sports", "esports").contains(area))
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "未知匹配领域");
        if ("esports".equals(area)) esports.requireEnabled();
        accounts.me(actor);
        var common = mapper.basics(actor);
        return new Summary(area, switch (area) {
            case "sports" -> sports(actor, common);
            case "esports" -> games(actor, common);
            default -> general(actor, common);
        });
    }

    private static State filled(boolean value) { return value ? FILLED : EMPTY; }
    private static Check line(String field, State value, boolean allowed) {
        return new Check(field, value, allowed, false);
    }
    private static State intent(String mode, boolean stale) {
        return switch (mode) {
            case "UNKNOWN" -> EMPTY;
            case "NONE" -> NONE;
            case "SELECTED" -> stale ? CHECK : FILLED;
            default -> CHECK;
        };
    }
    private static State history(List<Saved> items, State none) {
        if (items.isEmpty()) return EMPTY;
        if (items.size() > 20) return SEE_SAVED;
        if (items.stream().anyMatch(i -> !i.usable())) return CHECK;
        return items.stream().allMatch(i -> "NONE".equals(i.mode())) ? none : SOME_SAVED;
    }

    private List<Check> general(long actor, Basics b) {
        var g = mapper.general(actor);
        var view = experiences.read(actor);
        var domains = Set.of("ACADEMIC", "TECHNOLOGY", "ENTREPRENEURSHIP", "ARTS");
        long declared = view.domains().stream().filter(item -> domains.contains(item.categoryCode().name())
                && item.state() != ExperienceMatchingSettingsDtos.State.UNDECLARED).count();
        var experience = declared == 0 ? UNDECLARED : declared == domains.size() ? DECLARED : PARTIAL_DECLARATION;
        return List.of(
            line("SKILLS", filled(b.skills()), b.allowSkills()),
            line("COMMON_TIME", filled(b.availability()), b.allowTime()),
            line("GOALS", filled(b.goals()), b.allowGoals()),
            line("PREFERENCES", filled(b.preferences()), b.allowPreferences()),
            line("MODE", filled(g.cooperation()), g.allowMode()),
            line("CITY", g.staleCity() ? CHECK : filled(g.city()), g.allowCity()),
            line("EXPERIENCE", experience, view.useForMatching()));
    }

    private List<Check> sports(long actor, Basics b) {
        var s = mapper.sport(actor);
        return List.of(
            line("SPORT", intent(s.mode(), s.stale()), s.allowSport()),
            line("POSITION", history(mapper.positions(actor), NONE), s.allowPosition()),
            line("LEVEL", history(mapper.levels(actor), NONE), s.allowLevel()),
            line("VENUE", history(mapper.venues(actor), NO_VENUE), s.allowVenue()),
            line("TIME", filled(b.availability()), s.allowTime()),
            line("GOALS", filled(b.goals()), b.allowGoals()));
    }

    private List<Check> games(long actor, Basics b) {
        var game = mapper.game(actor);
        var players = mapper.players(actor);
        // 来源授权版本变化时，必须复用原有授权服务的有效性判断，不能用开关的历史值。
        var access = permissions.read(actor).fields();
        return java.util.Arrays.stream(Field.values()).map(field -> {
            State state = switch (field) {
                case GAME -> intent(game.mode(), game.stale());
                case PLATFORM -> history(mapper.platforms(actor), NONE);
                case REGION -> history(mapper.regions(actor), NONE);
                case ROLE -> player(players, Player::roleFilled, Player::validRoles);
                case RANK -> player(players, Player::rankFilled, p -> p.validSeason() && p.validRoles());
                case TIME -> filled(b.availability());
                case GOAL -> filled(b.goals());
                case COMMUNICATION -> filled(b.preferences());
            };
            var grant = access.get(field);
            return new Check(field.name(), state, grant.canUse() && grant.use(), !grant.canUse());
        }).toList();
    }

    private static State player(List<Player> all, Predicate<Player> has, Predicate<Player> valid) {
        var selected = all.stream().filter(Player::selectable).toList();
        if (selected.isEmpty()) return all.isEmpty() ? SELECT_REGION : CHECK_REGION;
        if (selected.stream().anyMatch(p -> has.test(p) && !valid.test(p))) return CHECK;
        if (selected.stream().allMatch(has)) return FILLED;
        return selected.stream().anyMatch(has) ? PARTIAL : EMPTY;
    }
}
