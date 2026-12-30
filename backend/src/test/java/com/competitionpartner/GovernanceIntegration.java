package com.competitionpartner;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;

/**
 * 审核、提醒、评价的真实 HTTP 测试使用同一组功能开关。
 * Spring 会缓存服务实例，连续执行时上一组的本机请求会占用下一组的限额。
 * 每个场景组重新启动应用，保留组内并发、重复请求与审核写入的原有限流。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "app.private-reviews.enabled=true", "app.review-score-sharing.enabled=true",
    "app.review-disclosure.enabled=true", "app.review-appeals.enabled=true",
    "app.review-appeal-access.enabled=true", "app.review-appeal-decisions.enabled=true",
    "app.auth-rate-limit.registrations-per-minute=1000", "app.auth-rate-limit.logins-per-minute=1000",
    "app.review-windows.reads-per-minute=1000", "app.review-windows.writes-per-minute=1000"
})
@interface GovernanceIntegration {}
