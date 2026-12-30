package com.competitionpartner;

import com.competitionpartner.common.ApiException;
import com.competitionpartner.modules.matching.dto.SportLevelScaleDtos.*;
import com.competitionpartner.modules.matching.service.SportLevelScaleService;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SportLevelScaleValidationTest {
    Create definition(List<LevelInput> levels) { return new Create("SYNTH_V1", " 合成量表 ", levels, " 自动化 "); }

    @Test void preservesExplicitLevelOrderAndTrimsOnlyLabels() {
        var input = List.of(new LevelInput("LEVEL_B", " 合成乙 "), new LevelInput("LEVEL_A", "合成甲"));
        var value = SportLevelScaleService.definition(definition(input));
        assertEquals("合成量表", value.name()); assertEquals("自动化", value.reason());
        assertEquals(List.of("LEVEL_B", "LEVEL_A"), value.levels().stream().map(LevelInput::code).toList());
        assertEquals("合成乙", value.levels().get(0).name());
        assertThrows(UnsupportedOperationException.class, () -> value.levels().clear());
    }
    @Test void rejectsIncompleteDuplicateAndOversizeDefinitions() {
        var one = new LevelInput("LEVEL_A", "合成甲");
        for (var levels : List.of(List.<LevelInput>of(), List.of(one), List.of(one, one),
                Collections.nCopies(21, one), Arrays.asList(one, null)))
            assertThrows(ApiException.class, () -> SportLevelScaleService.definition(definition(levels)));
        assertThrows(ApiException.class, () -> SportLevelScaleService.definition(definition(null)));
        assertThrows(ApiException.class, () -> SportLevelScaleService.definition(null));
        var twenty = IntStream.range(0, 20).mapToObj(i -> new LevelInput("LEVEL_" + i, "合成" + i)).toList();
        assertEquals(20, SportLevelScaleService.definition(definition(twenty)).levels().size());
    }
    @Test void rejectsUnstableCodesAndHiddenLabels() {
        var levels = List.of(new LevelInput("LEVEL_A", "合成甲"), new LevelInput("LEVEL_B", "合成乙"));
        for (String code : Arrays.asList(null, "X", "lower", " AA", "A-B", "等级", "A".repeat(41)))
            assertThrows(ApiException.class, () -> SportLevelScaleService.definition(new Create(code, "合成", levels, "测试")));
        for (String label : Arrays.asList(null, " ", "隐\u200b藏", "x\ny", "名".repeat(61)))
            assertThrows(ApiException.class, () -> SportLevelScaleService.definition(
                    definition(List.of(new LevelInput("LEVEL_A", label), levels.get(1)))));
    }
}
