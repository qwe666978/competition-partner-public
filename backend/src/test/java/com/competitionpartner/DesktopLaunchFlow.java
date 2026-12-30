package com.competitionpartner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

// 显式运行的桌面浏览器流程，使用隔离数据库。
// 这里不能写死评价开关，否则漏配日常启动脚本时，测试仍会通过。
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
    "app.auth-rate-limit.registrations-per-minute=1000", "app.auth-rate-limit.logins-per-minute=1000"})
class DesktopLaunchFlow extends ReviewAppealAccessTestSupport {
    @Test void ordinaryLauncherCoversReviewThroughPrivateAppealDecision() throws Exception {
        assertEquals("competition_partner_test", db.queryForObject("SELECT DATABASE()", String.class));
        assertEquals(13318, db.queryForObject("SELECT @@port", Integer.class));

        // submitted() 用两个账号真实提交五维，单独授权，读取对方评分后发起申诉。
        var appeal = submitted();
        var reviewer = reviewer("MODERATOR");
        String claim = task(appeal) + "/claim";
        // 三个测试账号共用本机 IP。准备、两次评价、授权、申诉已用满本分钟 5 次写入。
        // 按真实固定分钟窗口等到下一分钟，保留服务端的限流与鉴权顺序。
        TimeUnit.MILLISECONDS.sleep(60_100L - System.currentTimeMillis() % 60_000L);
        assertEquals(404, reviewer.send("POST",claim,claimBody(),key(),true).statusCode());
        authorize(appeal);
        data(reviewer.send("POST",claim,claimBody(),key(),true),200);
        var decision = Map.of("policyVersion","REVIEW_APPEAL_DECISION_V1",
            "outcome","KEEP_RULES","explanation","合成验收说明","confirmed",true);
        data(reviewer.send("POST",task(appeal)+"/decision",decision,key(),true),200);
        assertEquals(404, reviewer.send("GET",task(appeal),null,null,false).statusCode());
        String result = root(appeal) + "/decision";
        var receipt = data(appeal.f().b().send("GET",result,null,null,false),200);
        assertEquals("KEEP_RULES",receipt.path("outcome").asText());

        var owner = appeal.f().b();
        var assistant = data(owner.send("GET","/assistant/status",null,null,false),200);
        assertTrue(assistant.path("eligible").asBoolean());
        assertTrue(assistant.path("configured").isBoolean());
        assertFalse(assistant.get("configured").asBoolean(), "Invalid model configuration must only disable the assistant");
        String experience = createId(owner);
        String base = "/me/experiences/" + experience;
        data(owner.send("POST",base+"/publication-settings",Map.of("expectedVersion",0,"expectedContentVersion",1,
            "enabled",true,"fields",List.of(),"policyVersion","RESUME_PUBLICATION_V1","consentAccepted",true),key(),true),200);
        data(owner.send("POST","/me/resume-publication",Map.of("expectedVersion",0,"enabled",true,
            "publicName","合成公开名","policyVersion","PUBLIC_RESUME_V1","consentAccepted",true),key(),true),200);
        data(owner.send("POST",base+"/publication",Map.of("expectedVersion",0,"expectedProfileVersion",1,
            "expectedContentVersion",1,"expectedSettingsVersion",1,"policyVersion","PUBLIC_RESUME_V1","consentAccepted",true),key(),true),200);
        var second = content();
        second.put("title","合成私有经历");
        data(owner.create(second,key()),201);
        var directory=Path.of(System.getenv("ASSISTANT_TEST_OUTPUT"));
        Files.createDirectories(directory);
        var input=Files.createTempFile(directory,"desktop-", ".json");
        try {
            Files.writeString(input,json.writeValueAsString(Map.of("email",owner.email,"password",password,"experience",experience)));
            var project=Path.of(System.getProperty("assistant.project.root"));
            var process=new ProcessBuilder("node","scripts/test-desktop-workflow.mjs",Integer.toString(port),input.toString())
                .directory(project.toFile()).inheritIO().start();
            if (!process.waitFor(90,TimeUnit.SECONDS)) {
                process.destroyForcibly();
                fail("Desktop workflow timed out");
            }
            assertEquals(0,process.exitValue(),"Desktop workflow failed");
            assertEquals(0,data(owner.send("GET","/notifications/unread-count",null,null,false),200).asInt());
        } finally {
            Files.deleteIfExists(input);
        }
    }
}
