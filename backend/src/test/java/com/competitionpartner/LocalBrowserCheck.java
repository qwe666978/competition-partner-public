package com.competitionpartner;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

/** 浏览器只连接这次测试启动的后端。合成登录信息走进程管道，不写文件或命令行。 */
final class LocalBrowserCheck {
    private LocalBrowserCheck() {}

    static boolean enabled() {
        return "1".equals(System.getenv("CP_LOCAL_BROWSER"));
    }

    static void run(JdbcTemplate db, int port, String flow, Map<String, ?> fixture) throws Exception {
        assertTrue(enabled());
        assertEquals("competition_partner_test", db.queryForObject("SELECT DATABASE()", String.class));
        assertEquals(13318, db.queryForObject("SELECT @@port", Integer.class));
        assertTrue(port > 0 && port != 8080);
        var project = Path.of(System.getProperty("assistant.project.root"));
        Files.createDirectories(Path.of(System.getenv("ASSISTANT_TEST_OUTPUT")));
        var worker = new ProcessBuilder("node", "scripts/test-local-workspace.mjs",
            Integer.toString(port), flow).directory(project.toFile())
            .redirectOutput(ProcessBuilder.Redirect.INHERIT).redirectError(ProcessBuilder.Redirect.INHERIT);
        // 浏览器不需要数据库口令。
        worker.environment().keySet().removeIf(k -> k.contains("PASSWORD") || k.endsWith("_API_KEY"));
        var child = worker.start();
        try {
            try (var input = child.getOutputStream()) {
                input.write(new ObjectMapper().writeValueAsBytes(fixture));
            }
            assertTrue(child.waitFor(180, TimeUnit.SECONDS), "Edge timed out: " + flow);
            assertEquals(0, child.exitValue(), "Check local-" + flow + ".json");
        } finally {
            if (child.isAlive()) child.destroyForcibly();
        }
    }
}
