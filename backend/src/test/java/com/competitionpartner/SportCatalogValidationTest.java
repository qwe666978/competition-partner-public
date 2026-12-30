package com.competitionpartner;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.competitionpartner.modules.matching.service.SportCatalogService;
class SportCatalogValidationTest {
 @Test void stableCodesAreExplicit(){assertEquals("S_TEST_1",SportCatalogService.code("S_TEST_1"));for(String s:new String[]{null,"x","ab","中文"," A1","A-1","A".repeat(41)})assertThrows(RuntimeException.class,()->SportCatalogService.code(s));}
 @Test void namesAreReadable(){assertEquals("合成运动",SportCatalogService.label(" 合成运动 "));for(String s:new String[]{null," ","x\u200by","x\u0000y","x".repeat(61)})assertThrows(RuntimeException.class,()->SportCatalogService.label(s));}
}
