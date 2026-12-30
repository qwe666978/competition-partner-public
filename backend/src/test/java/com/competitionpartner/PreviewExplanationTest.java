package com.competitionpartner;
import com.competitionpartner.modules.matching.service.PreviewExplanation;
import com.competitionpartner.modules.matching.domain.RuleMatch.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class PreviewExplanationTest {
    @Test void esportsRemainingConditionsDoNotIncludeImplementedRegionCheck(){
        var s=PreviewExplanation.explain(Group.NEEDS_CONFIRMATION,List.of(new HardCheck("ESPORT_REGION",HardState.PASS),new HardCheck("ESPORT_RANK",HardState.UNKNOWN)));
        assertTrue(s.contains("赛季、段位资料或授权待确认"));
        assertFalse(s.contains("区服、赛季"));
    }
    @Test void failureReasonsAreFixedOrderedAndDoNotRevealInternalCodes(){
        var checks=List.of(new HardCheck("COOPERATION_MODE",HardState.FAIL),new HardCheck("HARD_SKILLS",HardState.FAIL),new HardCheck("COMMON_TIME_MINIMUM",HardState.FAIL));
        var a=PreviewExplanation.explain(Group.EXCLUDED,checks);var reversed=new ArrayList<>(checks);Collections.reverse(reversed);
        assertEquals(a,PreviewExplanation.explain(Group.EXCLUDED,reversed));assertTrue(a.contains("岗位硬技能条件不满足；共同时间未达到岗位硬下限；合作方式条件不满足"));assertFalse(a.contains("COOPERATION_MODE"));assertTrue(a.length()<500);
    }
    @Test void unknownNeverBecomesFailedOrGuaranteed(){
        var s=PreviewExplanation.explain(Group.NEEDS_CONFIRMATION,List.of(new HardCheck("COOPERATION_MODE",HardState.UNKNOWN)));
        assertTrue(s.contains("待确认：合作方式资料、授权或岗位声明尚无法核对"));assertFalse(s.contains("不满足："));assertTrue(s.contains("本人及官方确认"));
    }
    @Test void passDoesNotBecomeAPositiveRecommendation(){
        var s=PreviewExplanation.explain(Group.NEEDS_CONFIRMATION,List.of(new HardCheck("COOPERATION_MODE",HardState.PASS)));
        assertFalse(s.contains("方式条件不满足"));assertFalse(s.contains("待确认：合作方式"));assertTrue(s.contains("不代表其他条件已满足"));
    }
    @Test void futureCodesNeverPassThroughToResponse(){
        var s=PreviewExplanation.explain(Group.EXCLUDED,List.of(new HardCheck("PRIVATE_MEMBER_DATA",HardState.FAIL)));
        assertFalse(s.contains("PRIVATE_MEMBER_DATA"));assertFalse(s.contains("不满足："));assertTrue(s.contains("部分可判断条件"));
    }
    @Test void unsupportedDomainDoesNotBorrowPersonalReasons(){
        var s=PreviewExplanation.explain(Group.DOMAIN_UNSUPPORTED,List.of(new HardCheck("HARD_SKILLS",HardState.FAIL)));
        assertEquals("该领域的匹配条件尚未实现，请使用普通招募浏览。",s);
    }
    @Test void mixedStatesRemainDistinctAndBounded(){
        var s=PreviewExplanation.explain(Group.EXCLUDED,List.of(new HardCheck("HARD_SKILLS",HardState.FAIL),new HardCheck("COMMON_TIME_MINIMUM",HardState.UNKNOWN),new HardCheck("COOPERATION_MODE",HardState.UNKNOWN)));
        assertTrue(s.contains("不满足：岗位硬技能条件不满足"));assertTrue(s.contains("待确认：共同时间硬下限尚无法核对"));assertFalse(s.contains("匹配成功"));assertTrue(s.length()<500);
    }
}
