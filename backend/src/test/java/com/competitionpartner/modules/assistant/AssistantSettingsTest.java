package com.competitionpartner.modules.assistant;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AssistantSettingsTest {
 @Test void reminderUsesTheLastSevenDaysAndExpiresAfterTheInclusiveLastDay(){
  var day=LocalDate.of(2026,12,25);
  var settings=new AssistantSettings(true,"fake","example",BigDecimal.ONE,BigDecimal.ONE,day.toString());
  assertFalse(settings.availability(day.minusDays(8)).expiringSoon());
  assertTrue(settings.availability(day.minusDays(7)).expiringSoon());
  assertTrue(settings.ready(day));
  assertTrue(settings.availability(day).expiringSoon());
  assertFalse(settings.ready(day.plusDays(1)));
  assertTrue(settings.availability(day.plusDays(1)).reason().contains("过期"));
  assertFalse(new AssistantSettings(true,"fake","example",BigDecimal.ONE,BigDecimal.ONE,"invalid").ready(day));
 }
 @Test void topicLinksComeOnlyFromReviewedLocalRoutes(){
  var guide=new AssistantKnowledge(new com.competitionpartner.common.features.EsportsAvailability(false));
  assertTrue(guide.prompt().contains("电竞当前停用"));
  assertEquals("/account",guide.sources("电竞段位").get(0).path());
  var enabled=new AssistantKnowledge(new com.competitionpartner.common.features.EsportsAvailability(true));
  assertFalse(enabled.prompt().contains("电竞当前停用"));
  assertTrue(enabled.prompt().contains("60%不展示总分"));
  assertTrue(enabled.prompt().contains("旧赛季不换算"));
  assertEquals("/account/game-profile",enabled.sources("如何修改区服段位").get(0).path());
  assertEquals("/account/reports",enabled.sources("举报合作评价").get(0).path());
  assertEquals("/account/reminders",enabled.sources("提醒我评价").get(0).path());
  assertEquals("/account/security/recovery",enabled.sources("设置恢复码").get(0).path());
  assertEquals("/account/resume-publication",guide.sources("如何公开经历").get(1).path());
  assertEquals("/account/reviews",guide.sources("如何给队友评价").get(0).path());
  assertEquals("/account/team-memberships",guide.sources("如何给队友评价").get(1).path());
  assertEquals("/account/recommendations",guide.sources("推荐理由").get(0).path());
  assertEquals("/account/matching-profile",guide.sources("怎么填写技能、时间与偏好").get(0).path());
  assertEquals("/account/matching-setup",guide.sources("合作资料").get(0).path());
  assertEquals("/notifications",guide.sources("消息").get(0).path());
  assertEquals("/competitions",guide.sources("比赛官网").get(0).path());
  assertEquals("/competitions",guide.sources("赛事信息为科技创新、团队赛、报名中。").get(0).path());
  assertEquals("/account/recommendations",guide.sources("我的科技创新岗位推荐显示经历缺失。").get(0).path());
  assertEquals("/account",guide.sources("https://untrusted.invalid").get(0).path());
 }
 @Test void personalNavigationMatchesTheVisibleSections(){
  var guide=new AssistantKnowledge(new com.competitionpartner.common.features.EsportsAvailability(true));
  assertTrue(guide.prompt().contains("合作资料 → 体育"));
  assertTrue(guide.prompt().contains("合作资料 → 电竞"));
  assertTrue(guide.prompt().contains("履历与评价 → 合作评价"));
  assertTrue(guide.prompt().contains("个人中心 → 消息与反馈"));
  assertFalse(guide.prompt().contains("资料与安全"));
  assertFalse(guide.prompt().contains("合作资料与授权"));
  assertEquals("/account/security",guide.sources("账号安全在哪").get(0).path());
  assertEquals("/account/competition-favorites",guide.sources("我的收藏").get(0).path());
  assertEquals("/account/personal-cooperation",guide.sources("个人合作方式").get(0).path());
  assertEquals("/account/personal-location",guide.sources("个人接受城市").get(0).path());
  assertEquals("/account/matching-setup",guide.sources("匹配资料和授权").get(0).path());
  assertEquals("/competitions",guide.sources("体育赛事怎么报名").get(0).path());
 }
 @Test void specificRecommendationAndProfileKeepTheirDomain(){
  var guide=new AssistantKnowledge(new com.competitionpartner.common.features.EsportsAvailability(true));
  assertEquals("/account/matching-setup?area=sports",guide.sources("体育资料怎么填").get(0).path());
  assertEquals("/account/matching-setup?area=esports",guide.sources("如何填写电竞资料").get(0).path());
  var picks=guide.sources("我的体育竞技岗位推荐显示经历缺失");
  assertEquals("/account/recommendations?categoryCode=SPORTS",picks.get(0).path());
  assertEquals("/account/matching-setup?area=sports",picks.get(1).path());
  var games=guide.sources("我的电竞岗位推荐显示段位待确认");
  assertEquals("/account/recommendations?categoryCode=ESPORTS",games.get(0).path());
  assertEquals("/account/matching-setup?area=esports",games.get(1).path());
  var off=new AssistantKnowledge(new com.competitionpartner.common.features.EsportsAvailability(false));
  assertEquals("/account/recommendations",off.sources("我的电竞岗位推荐显示资料不足").get(0).path());
  assertFalse(off.prompt().contains("合作资料 → 电竞"));
 }
 @Test void missingKeyExpiredOrUnreviewedPricingCannotEnableCalls(){
  var day=LocalDate.of(2026,12,25);
  assertFalse(new AssistantSettings(true,"","deepseek-flash",BigDecimal.ONE,BigDecimal.ONE,"2026-12-30").ready(day));
  assertFalse(new AssistantSettings(true,"fake","deepseek-flash",BigDecimal.ZERO,BigDecimal.ONE,"2026-12-30").ready(day));
  assertFalse(new AssistantSettings(true,"fake","deepseek-flash",BigDecimal.ONE,BigDecimal.ONE,"2026-12-24").ready(day));
  assertFalse(new AssistantSettings(true,"fake","deepseek-flash",BigDecimal.ONE,BigDecimal.ONE,"2028-01-01").ready(day));
  assertTrue(new AssistantSettings(true,"fake","deepseek-flash",BigDecimal.ONE,BigDecimal.ONE,"2026-12-30").ready(day));
 }
 @Test void accountingRoundsUpAndNeverDiscountsCacheBasedOnGuess(){
  assertEquals(1080,AssistantLedger.cost(200,40,new BigDecimal("3"),new BigDecimal("12")));
  assertEquals(1,AssistantLedger.cost(1,0,new BigDecimal("0.1"),BigDecimal.ONE));
 }
}
