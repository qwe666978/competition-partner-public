package com.competitionpartner;

import com.competitionpartner.modules.resume.dto.EvidenceDecisionDtos.Decide;
import com.competitionpartner.modules.resume.service.EvidenceDecisionService;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class EvidenceDecisionValidationTest {
    final String key = UUID.randomUUID().toString();

    @Test void requiresAnExplicitFinalDecisionVersionAndBoundedNonblankExplanation() {
        for (var input : new Decide[]{null, new Decide(null,"APPROVED","说明"),
            new Decide(0L,"APPROVED","说明"), new Decide(9007199254740991L,"APPROVED","说明"),
            new Decide(2L,"PENDING","说明"), new Decide(2L,null,"说明"), new Decide(2L,"APPROVED",null),
            new Decide(2L,"REJECTED","　\t \n"), new Decide(2L,"REJECTED","\u00a0"),
            new Decide(2L,"APPROVED","字".repeat(1001)), new Decide(2L,"APPROVED","无效\u0000字符")}) {
            assertThrows(RuntimeException.class, () -> EvidenceDecisionService.validate(input,key));
        }
        assertThrows(RuntimeException.class, () -> EvidenceDecisionService.validate(new Decide(2L,"APPROVED","说明"),"short"));
    }

    @Test void preservesMeaningfulTextAndCountsUnicodeCodePoints() {
        assertEquals("材料相符\n仅此版本", EvidenceDecisionService.validate(new Decide(2L,"APPROVED"," 材料相符\n仅此版本　"),key));
        String emoji = "\uD83D\uDCDA".repeat(1000);
        assertEquals(emoji, EvidenceDecisionService.validate(new Decide(2L,"REJECTED",emoji),key));
        assertThrows(RuntimeException.class, () -> EvidenceDecisionService.validate(new Decide(2L,"REJECTED",emoji+"字"),key));
    }

    @Test void neverCoercesDecisionNoteOrVersion() {
        var json = new ObjectMapper();
        for (String version : List.of("\"2\"","2.0","true")) {
            assertThrows(RuntimeException.class, () -> json.readValue("{\"expectedRequestVersion\":"+version+",\"decision\":\"APPROVED\",\"note\":\"说明\"}",Decide.class));
        }
        for (String raw : List.of("{\"expectedRequestVersion\":2,\"decision\":true,\"note\":\"说明\"}",
            "{\"expectedRequestVersion\":2,\"decision\":\"APPROVED\",\"note\":123}")) {
            assertThrows(RuntimeException.class, () -> json.readValue(raw,Decide.class));
        }
    }
}
