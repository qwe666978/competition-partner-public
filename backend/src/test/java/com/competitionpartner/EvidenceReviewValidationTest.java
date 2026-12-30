package com.competitionpartner;
import com.competitionpartner.modules.resume.dto.EvidenceReviewDtos.*;
import com.competitionpartner.modules.resume.service.EvidenceReviewService;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class EvidenceReviewValidationTest {
    final ObjectMapper json=new ObjectMapper();
    final String a="22222222-2222-4222-8222-222222222222",b="33333333-3333-4333-8333-333333333333",key=UUID.randomUUID().toString();
    @Test void requiresExplicitConsentAndBoundedDistinctUuidSelection(){
        for(var c:new Submit[]{new Submit(null,"EVIDENCE_REVIEW_V1",List.of(a),null),new Submit(null,"EVIDENCE_REVIEW_V1",List.of(a),false),new Submit(null,"EVIDENCE_REVIEW_V1",List.of(),true),new Submit(null,"EVIDENCE_REVIEW_V1",List.of(a,a),true),new Submit(null,"EVIDENCE_REVIEW_V1",List.of("../bad"),true),new Submit("bad","EVIDENCE_REVIEW_V1",List.of(a),true)})assertThrows(RuntimeException.class,()->EvidenceReviewService.validate(c,key));
        assertEquals(List.of(a,b),EvidenceReviewService.validate(new Submit(null,"EVIDENCE_REVIEW_V1",List.of(b,a),true),key));
        assertThrows(RuntimeException.class,()->EvidenceReviewService.validate(new Submit(null,"EVIDENCE_REVIEW_V1",List.of(a),true),"short"));
    }
    @Test void neverCoercesStringsOrNumbersIntoConsentAndRequestVersion(){
        for(String raw:List.of("\"true\"","1","{}"))assertThrows(RuntimeException.class,()->json.readValue("{\"fileIds\":[\""+a+"\"],\"consentAccepted\":"+raw+"}",Submit.class));
        for(String raw:List.of("\"1\"","1.0","true"))assertThrows(RuntimeException.class,()->json.readValue("{\"expectedRequestVersion\":"+raw+"}",Withdraw.class));
    }
}
