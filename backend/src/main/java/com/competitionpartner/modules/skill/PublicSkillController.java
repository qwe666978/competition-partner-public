package com.competitionpartner.modules.skill;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.common.ApiResponse;
import io.swagger.v3.oas.annotations.Parameter;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

/** Public vocabulary only; never exposes an individual's profile, preferences or skill level. */
@RestController
@RequestMapping("/api/v1/recruitment-skills")
public class PublicSkillController {
    private final SkillCatalog catalog;
    public PublicSkillController(SkillCatalog catalog){this.catalog=catalog;}
    @GetMapping
    public ApiResponse<List<SkillCatalog.Skill>> list(@Parameter(hidden=true) @RequestParam MultiValueMap<String,String> query) {
        if(!query.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","技能字典不接受查询参数");
        return ApiResponse.of(catalog.publicSkills());
    }
}
