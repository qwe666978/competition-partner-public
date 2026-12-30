package com.competitionpartner;
import com.competitionpartner.modules.resume.dto.ExperienceEventDtos.Change;
import com.competitionpartner.modules.resume.service.ExperienceEventService;
import com.competitionpartner.common.ApiException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ExperienceEventValidationTest {
    static final String KEY="synthetic-event-operation";
    @Test void explicitActionsAndExactIdsAccept(){assertDoesNotThrow(()->ExperienceEventService.validate(new Change(1L,"LINK","42","43"),KEY));assertDoesNotThrow(()->ExperienceEventService.validate(new Change(2L,"UNLINK",null,null),KEY));}
    @Test void missingAmbiguousOrUnsafeInputsReject(){for(var c:new Change[]{new Change(1L,null,null,null),new Change(1L,"UNLINK","42",null),new Change(1L,"LINK","42",null),new Change(0L,"LINK","42","43"),new Change(1L,"LINK","01","43"),new Change(1L,"LINK","42","9223372036854775808")})assertThrows(ApiException.class,()->ExperienceEventService.validate(c,KEY));assertThrows(ApiException.class,()->ExperienceEventService.validate(new Change(1L,"LINK","42","43"),"short"));}
    @Test void searchEscapesWildcardsAndRejectsControlOrExcessiveText(){assertEquals("%100!%!_!!%",ExperienceEventService.pattern("100%_!"));assertNull(ExperienceEventService.pattern(" "));assertThrows(ApiException.class,()->ExperienceEventService.pattern("x".repeat(101)));assertThrows(ApiException.class,()->ExperienceEventService.pattern("x\n"));}
}
