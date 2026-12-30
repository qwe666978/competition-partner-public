package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.service.SportPositionService;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SportPositionValidationTest {
    @Test void codeIsStableAsciiAndNeverImplicitlyNormalized() {
        assertEquals("POSITION_1", SportPositionService.code("POSITION_1"));
        for (String value : new String[]{null, "", "X", "lower", " AA", "A-B", "位置", "A".repeat(41)})
            assertThrows(ApiException.class, () -> SportPositionService.code(value));
    }

    @Test void namesTrimButRejectHiddenControlsAndOversize() {
        assertEquals("合成位置", SportPositionService.name("  合成位置  "));
        for (String value : new String[]{null, " ", "隐藏\u200b字符", "x\ny", "x\u0000y", "名".repeat(61)})
            assertThrows(ApiException.class, () -> SportPositionService.name(value));
    }
}
