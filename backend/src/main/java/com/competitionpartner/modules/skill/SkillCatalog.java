package com.competitionpartner.modules.skill;

import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Small initial vocabulary. This catalog does not imply complete sports/esports profiles. */
@Component
public class SkillCatalog {
    public record Option(String code,String label) {}
    public record Level(int value,String label) {}
    public record Skill(String id,String domain,String code,String name) {}
    public record Options(List<Option> domains,List<Level> levels,List<Option> cooperationModes,
                          List<Option> goals,List<Option> cooperationPreferences,List<Skill> skills) {}
    public static final List<Option> DOMAINS=List.of(
        new Option("ACADEMIC","学术知识"),new Option("TECHNOLOGY","科技创新"),
        new Option("ENTREPRENEURSHIP","创新创业"),new Option("ARTS","艺术设计"),
        new Option("SPORTS","体育竞技"),new Option("ESPORTS","电竞"));
    public static final List<Option> MODES=List.of(new Option("ONLINE","线上合作"),new Option("OFFLINE","线下合作"),new Option("HYBRID","线上与线下结合"));
    public static final List<Option> GOALS=List.of(new Option("LEARNING","学习成长"),new Option("AWARD","争取奖项"),new Option("PORTFOLIO","完成作品"),new Option("LONG_TERM","长期合作"));
    public static final List<Option> PREFERENCES=List.of(new Option("STRUCTURED","明确分工和计划"),new Option("FLEXIBLE","灵活安排"),new Option("REGULAR_UPDATES","定期同步进度"),new Option("ASYNC","接受异步协作"));
    public static final Set<String> MODE_CODES=codes(MODES), GOAL_CODES=codes(GOALS), PREFERENCE_CODES=codes(PREFERENCES);
    private final SkillMapper mapper;
    public SkillCatalog(SkillMapper mapper) { this.mapper=mapper; }
    public List<Skill> publicSkills() { return mapper.enabledSkills(); }
    public Options options() {
        return new Options(DOMAINS,List.of(new Level(1,"了解"),new Level(2,"基础"),new Level(3,"可独立完成"),new Level(4,"熟练"),new Level(5,"可指导他人")),MODES,GOALS,PREFERENCES,mapper.enabledSkills());
    }
    private static Set<String> codes(List<Option> options) { return options.stream().map(Option::code).collect(java.util.stream.Collectors.toUnmodifiableSet()); }
}
