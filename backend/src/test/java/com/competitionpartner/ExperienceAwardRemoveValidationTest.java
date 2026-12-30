package com.competitionpartner;
import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.resume.dto.ExperienceAwardDtos.Remove;
import com.competitionpartner.modules.resume.service.ExperienceAwardService;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ExperienceAwardRemoveValidationTest {
    @Test void explicitVersionAndSafeKeyAccept(){assertDoesNotThrow(()->ExperienceAwardService.validateRemove(new Remove(2L),"synthetic-remove-operation"));}
    @Test void invalidVersionOrKeyReject(){for(Long v:new Long[]{null,0L,-1L,9007199254740992L})assertThrows(ApiException.class,()->ExperienceAwardService.validateRemove(new Remove(v),"synthetic-remove-operation"));for(String k:new String[]{null,"short","unsafe.key906240517"})assertThrows(ApiException.class,()->ExperienceAwardService.validateRemove(new Remove(1L),k));assertThrows(ApiException.class,()->ExperienceAwardService.validateRemove(null,"synthetic-remove-operation"));}
}
