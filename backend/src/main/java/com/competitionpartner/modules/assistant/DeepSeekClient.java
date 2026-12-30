package com.competitionpartner.modules.assistant;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.Flow;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import static com.competitionpartner.modules.assistant.AssistantLedger.error;

@Component
public class DeepSeekClient implements AssistantModelClient {
    private final AssistantSettings settings;
    private final ObjectMapper json=new ObjectMapper();
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
        .version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NEVER).build();
    public DeepSeekClient(AssistantSettings settings){this.settings=settings;}
    public Reply complete(List<Map<String,String>> messages){
        try{
            var body=json.writeValueAsString(Map.of("model",settings.model,"messages",messages,
                "max_tokens",AssistantSettings.OUTPUT_TOKENS,"stream",false,"thinking",Map.of("type","disabled")));
            var request=HttpRequest.newBuilder(URI.create("https://api.deepseek.com/chat/completions"))
                .timeout(Duration.ofSeconds(AssistantSettings.TIMEOUT_SECONDS))
                .header("Authorization","Bearer "+settings.key).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            // Whole-response timeout and a bounded subscriber; never follow provider redirects.
            var pending=http.sendAsync(request,info->new LimitedBody());
            HttpResponse<String> response;
            try{response=pending.get(AssistantSettings.TIMEOUT_SECONDS,TimeUnit.SECONDS);}
            catch(Exception e){pending.cancel(true);throw e;}
            if(response.statusCode()!=200)throw error(HttpStatus.BAD_GATEWAY,"ASSISTANT_PROVIDER_UNAVAILABLE","DeepSeek返回HTTP "+response.statusCode()+"，请核对接口配置或稍后再试；未自动重试");
            var root=json.readTree(response.body());var message=root.path("choices").path(0).path("message");
            String text=message.path("content").asText("");
            if(text.isBlank() || text.length()>6000 || message.hasNonNull("tool_calls"))throw new IllegalArgumentException();
            var usage=root.path("usage");
            Long input=usage.path("prompt_tokens").isIntegralNumber()?usage.path("prompt_tokens").asLong():null;
            Long output=usage.path("completion_tokens").isIntegralNumber()?usage.path("completion_tokens").asLong():null;
            if(input!=null&&(input<0||input>1_000_000))input=null;
            if(output!=null&&(output<0||output>1_000_000))output=null;
            return new Reply(text,input,output);
        }catch(com.competitionpartner.common.ApiException e){throw e;}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw unavailable();}
        catch(Exception e){throw unavailable();} // Do not expose provider body, headers or exception messages.
    }
    private static com.competitionpartner.common.ApiException unavailable(){return error(HttpStatus.BAD_GATEWAY,"ASSISTANT_PROVIDER_UNAVAILABLE","助手未能取得完整回答，费用额度已保守保留；未自动重试");}
    private static final class LimitedBody implements HttpResponse.BodySubscriber<String> {
        private final CompletableFuture<String> result=new CompletableFuture<>();
        private final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        public CompletionStage<String> getBody(){return result;}
        public void onSubscribe(Flow.Subscription s){subscription=s;s.request(1);}
        public void onNext(List<ByteBuffer> chunks){
            for(var chunk:chunks){if(bytes.size()+chunk.remaining()>100_000){subscription.cancel();result.completeExceptionally(new IllegalStateException());return;}
                byte[] part=new byte[chunk.remaining()];chunk.get(part);bytes.writeBytes(part);}
            subscription.request(1);
        }
        public void onError(Throwable error){result.completeExceptionally(new IllegalStateException("provider response unavailable"));}
        public void onComplete(){result.complete(bytes.toString(StandardCharsets.UTF_8));}
    }
}
