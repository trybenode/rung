package com.trybenode.rung.agent;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.trybenode.rung.arbitration.ArbitrationModel;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Sends only the authorized manifest and a one-run credential to the isolated agent. */
@Component
public class PythonAgentClient implements ArbitrationModel {
    private static final Logger log=LoggerFactory.getLogger(PythonAgentClient.class);
    private final String url;
    private final AgentTokenService tokens;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    public PythonAgentClient(@Value("${rung.agent.url:http://127.0.0.1:8091}") String url,AgentTokenService tokens) { this.url=url; this.tokens=tokens; }
    @Override public String recommend(String manifest,UUID runId) {
        JsonObject response=send("/internal/analyze",manifest,runId,false);
        if (!response.keySet().equals(java.util.Set.of("recommendationJson"))) throw unavailable();
        try { return response.get("recommendationJson").getAsString(); }
        catch (RuntimeException e) { throw unavailable(); }
    }
    public JsonObject compareIdentity(String context,UUID runId) { return send("/internal/identity/compare",context,runId,true); }
    private JsonObject send(String path,String context,UUID runId,boolean identity) {
        try {
            URI base=URI.create(url);
            boolean loopback="http".equals(base.getScheme()) && List.of("127.0.0.1","localhost","::1").contains(base.getHost());
            if (!loopback && !"https".equals(base.getScheme())) throw unavailable();
            String digest=AgentTokenService.hash(context);
            String token=identity?tokens.issueIdentity(runId,digest):tokens.issue(runId,digest);
            JsonObject body=new JsonObject(); body.addProperty("runId",runId.toString()); body.addProperty("context",context);
            var request=HttpRequest.newBuilder(URI.create(url.replaceAll("/+$","")+path))
                    .timeout(Duration.ofSeconds(35)).header("Content-Type","application/json")
                    .header("Authorization","Bearer "+token).POST(HttpRequest.BodyPublishers.ofString(body.toString(),StandardCharsets.UTF_8)).build();
            var future=client.sendAsync(request,info->new LimitedBody()); HttpResponse<byte[]> result;
            try { result=future.get(35,TimeUnit.SECONDS); }
            catch (InterruptedException e) { future.cancel(true); Thread.currentThread().interrupt(); throw unavailable(); }
            catch (java.util.concurrent.TimeoutException e) { future.cancel(true); throw unavailable(); }
            if (result.statusCode()!=200) {
                log.warn("Agent run {} returned HTTP {}",runId,result.statusCode());
                throw unavailable();
            }
            return JsonParser.parseString(new String(result.body(),StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (ResponseStatusException e) { throw e; }
        catch (Exception e) { log.warn("Agent run {} request failed: {}",runId,e.getClass().getSimpleName()); throw unavailable(); }
    }
    private static ResponseStatusException unavailable() { return new ResponseStatusException(HttpStatus.BAD_GATEWAY,"Agent request failed"); }
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> result=new CompletableFuture<>();
        private final ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        @Override public CompletionStage<byte[]> getBody() { return result; }
        @Override public void onSubscribe(Flow.Subscription sub) { subscription=sub; sub.request(1); }
        @Override public void onNext(List<ByteBuffer> blocks) {
            for (ByteBuffer block:blocks) {
                if (block.remaining()>65536-buffer.size()) { subscription.cancel(); result.completeExceptionally(new IllegalStateException("Response too large")); return; }
                byte[] bytes=new byte[block.remaining()]; block.get(bytes); buffer.writeBytes(bytes);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable failure) { result.completeExceptionally(failure); }
        @Override public void onComplete() { result.complete(buffer.toByteArray()); }
    }
}
