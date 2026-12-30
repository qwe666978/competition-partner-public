package com.competitionpartner;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.ExperienceAwardDtos.Add;
import com.competitionpartner.modules.resume.service.ExperienceAwardService;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ExperienceAwardValidationTest {
    static final String KEY="synthetic-award-operation";
    @Test void normalizesExplicitTextWithoutInventingLevelOrDate(){var c=ExperienceAwardService.normalize(new Add(1L,"  合成奖项  ","  ",null),KEY);assertEquals("合成奖项",c.name());assertEquals("",c.levelText());assertNull(c.awardedOn());}
    @Test void rejectsMissingUnsafeOrExcessiveFields(){
        for(var c:new Add[]{new Add(null,"x","",null),new Add(0L,"x","",null),new Add(9007199254740992L,"x","",null),new Add(1L,null,"",null),new Add(1L," ","",null),new Add(1L,"x",null,null),new Add(1L,"x\n","",null),new Add(1L,"x","y".repeat(101),null),new Add(1L,"x".repeat(101),"",null),new Add(1L,"x","",LocalDate.of(999,1,1))})assertThrows(ApiException.class,()->ExperienceAwardService.normalize(c,KEY));
        assertThrows(ApiException.class,()->ExperienceAwardService.normalize(new Add(1L,"x","",null),"short"));
    }
    @Test void codePointBoundariesAndCalendarDateArePreserved(){var c=ExperienceAwardService.normalize(new Add(2L,"奖".repeat(100),"🥇".repeat(100),LocalDate.of(2024,2,29)),KEY);assertEquals(100,c.levelText().codePointCount(0,c.levelText().length()));assertEquals(LocalDate.of(2024,2,29),c.awardedOn());}
}
