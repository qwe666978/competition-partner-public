package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.service.GamePlatformService;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GamePlatformValidationTest {
    @Test void codeIsStableAsciiAndNeverImplicitlyNormalized() {
        assertEquals("POSITION_1", GamePlatformService.code("POSITION_1"));
        for (String value : new String[]{null, "", "X", "lower", " AA", "A-B", "平台", "A".repeat(41)})
            assertThrows(ApiException.class, () -> GamePlatformService.code(value));
    }

    @Test void namesTrimButRejectHiddenControlsAndOversize() {
        assertEquals("合成平台", GamePlatformService.name("  合成平台  "));
        for (String value : new String[]{null, " ", "隐藏\u200b字符", "x\ny", "x\u0000y", "名".repeat(61)})
            assertThrows(ApiException.class, () -> GamePlatformService.name(value));
    }
}
