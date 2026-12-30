package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.service.GameRegionService;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GameRegionValidationTest {
    @Test void codeIsStableAsciiAndNeverImplicitlyNormalized() {
        assertEquals("REGION_1", GameRegionService.code("REGION_1"));
        for (String value : new String[]{null, "", "X", "lower", " AA", "A-B", "平台", "A".repeat(41)})
            assertThrows(ApiException.class, () -> GameRegionService.code(value));
    }

    @Test void namesTrimButRejectHiddenControlsAndOversize() {
        assertEquals("合成平台", GameRegionService.name("  合成平台  "));
        for (String value : new String[]{null, " ", "隐藏\u200b字符", "x\ny", "x\u0000y", "名".repeat(61)})
            assertThrows(ApiException.class, () -> GameRegionService.name(value));
    }
}
