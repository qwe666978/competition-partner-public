package com.competitionpartner.modules.auth.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class ResendRecoveryMail implements RecoveryMail {
    private final String key;
    private final String from;
    private final boolean configured;
    private final ObjectMapper json=new ObjectMapper();
    private final HttpClient client=HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(4)).followRedirects(HttpClient.Redirect.NEVER).build();

    public ResendRecoveryMail(@Value("${app.account-mail.enabled:false}") boolean enabled,
            @Value("${app.account-mail.api-key:}") String key,@Value("${app.account-mail.from:}") String from) {
        this.key=key.strip();
        this.from=from.strip();
        configured=enabled && this.key.matches("[A-Za-z0-9._-]{16,256}")
            && this.from.matches("[A-Za-z0-9_.+%-]+@[A-Za-z0-9.-]+[.][A-Za-z]{2,63}");
    }
    public boolean enabled(){return configured;}

    public boolean deliver(String address,String code,boolean verification) {
        if(!enabled()) return false;
        String action=verification?"核实邮箱":"重设密码";
        try {
            var payload=json.writeValueAsString(Map.of("from",from,"to",List.of(address),
                "subject","竞赛搭子 · "+action,
                "text","你正在申请"+action+"。请在 10 分钟内回到站内输入一次性验证码 "+code+
                    " 。不要转发或告知他人。如非本人操作，请忽略本邮件。"));
            var request=HttpRequest.newBuilder(URI.create("https://api.resend.com/emails"))
                .timeout(Duration.ofSeconds(10)).header("Authorization","Bearer "+key)
                .header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(payload)).build();
            var response=client.send(request,HttpResponse.BodyHandlers.discarding());
            return response.statusCode()>=200 && response.statusCode()<300;
        } catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch(IOException|RuntimeException ex) {
            // 不记录地址、正文、发送头、提供商响应或异常参数。
            return false;
        }
    }
}
