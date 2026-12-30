package com.competitionpartner.modules.skill;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SkillMapper {
    @Select("SELECT CAST(id AS CHAR) AS id,domain,code,name FROM skills WHERE enabled=TRUE ORDER BY domain,id")
    List<SkillCatalog.Skill> enabledSkills();
}
