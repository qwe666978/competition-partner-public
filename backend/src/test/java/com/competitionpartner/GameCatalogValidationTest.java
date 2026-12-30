package com.competitionpartner;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import com.competitionpartner.modules.matching.service.GameCatalogService;
class GameCatalogValidationTest {
 @Test void stableCodesAreExplicit(){assertEquals("G_TEST_1",GameCatalogService.code("G_TEST_1"));for(String s:new String[]{null,"x","ab","中文"," A1","A-1","A".repeat(41)})assertThrows(RuntimeException.class,()->GameCatalogService.code(s));}
 @Test void namesAreReadable(){assertEquals("合成游戏",GameCatalogService.label(" 合成游戏 "));for(String s:new String[]{null," ","x\u200by","x\u0000y","x".repeat(61)})assertThrows(RuntimeException.class,()->GameCatalogService.label(s));}
}
