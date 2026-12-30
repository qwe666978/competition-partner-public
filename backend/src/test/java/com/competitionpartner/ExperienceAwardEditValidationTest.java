package com.competitionpartner;
import com.competitionpartner.modules.resume.service.ExperienceAwardService;
import com.competitionpartner.common.ApiException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ExperienceAwardEditValidationTest {
    @Test void targetUsesExactCanonicalUuid(){assertDoesNotThrow(()->ExperienceAwardService.validateAwardId("22222222-2222-4222-8222-222222222222"));for(String v:new String[]{null,"","1","ABCDEFAB-2222-4222-8222-222222222222","22222222-2222-4222-8222-222222222222/other"})assertThrows(ApiException.class,()->ExperienceAwardService.validateAwardId(v));}
}
