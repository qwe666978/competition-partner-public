package com.competitionpartner;
import com.competitionpartner.modules.matching.service.CityCatalogService;
import com.competitionpartner.modules.matching.dto.CityCatalogDtos.StateUpdate;
import com.competitionpartner.common.ApiException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class CityCatalogValidationTest {
    @Test void labelsAreTrimmedButNotMappedToOfficialCodes(){assertEquals("合成城市",CityCatalogService.label(" 合成城市 "));}
    @Test void blankControlInvisibleAndOversizedLabelsReject(){for(String v:new String[]{null," ","a\nb","a\u200bb","x".repeat(61)})assertThrows(ApiException.class,()->CityCatalogService.label(v));}
    @Test void exactBooleanAndIntegerAreRequired(){var json=new ObjectMapper();String good="{\"expectedVersion\":1,\"enabled\":false,\"reason\":\"合成\"}";assertDoesNotThrow(()->json.readValue(good,StateUpdate.class));for(String bad:new String[]{good.replace("false","1"),good.replace("false","\"false\""),good.replace(":1",":1.0"),good.replace(":1",":\"1\"")})assertThrows(RuntimeException.class,()->json.readValue(bad,StateUpdate.class));}
}
