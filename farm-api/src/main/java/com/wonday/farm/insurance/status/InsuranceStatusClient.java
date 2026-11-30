package com.wonday.farm.insurance.status;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class InsuranceStatusClient {
    private final HttpClient client;
    private final JsonMapper json;
    private final String baseUrl;
    private final String token;
    public InsuranceStatusClient(@Qualifier("farmInsuranceStatusHttpClient") HttpClient client, JsonMapper json,
            @Value("${farm.insurance-status.base-url:http://127.0.0.1:8080}") String baseUrl, @Value("${farm.insurance-status.service-token:}") String token) {
        this.client = client; this.json = json; this.baseUrl = baseUrl; this.token = token;
    }
    public InsuranceEnrollmentStatus find(long workerId) {
        // 기존 반대 방향 토큰과 브라우저 Cookie는 전달하지 않는다.
        if (workerId <= 0 || token == null || token.isBlank() || token.length() > 4096
                || token.chars().anyMatch(c -> c <= 32 || c >= 127)) throw new InsuranceStatusException();
        try {
            URI base = URI.create(baseUrl);
            if (!List.of("http", "https").contains(base.getScheme()) || base.getHost() == null
                    || base.getUserInfo() != null || base.getQuery() != null || base.getFragment() != null
                    || !(base.getPath().isEmpty() || base.getPath().equals("/"))) throw new InsuranceStatusException();
            var request = HttpRequest.newBuilder(base.resolve("/api/internal/farm/workers/" + workerId + "/insurance-status"))
                .timeout(Duration.ofSeconds(3)).GET().header("Accept", "application/json")
                .header("Authorization", "Bearer " + token).build();
            var response = send(request);
            if (response.statusCode() != 200 || !response.headers().firstValue("Content-Type")
                    .orElse("").split(";", 2)[0].trim().equalsIgnoreCase("application/json"))
                throw new InsuranceStatusException();
            var body = json.readTree(response.body());
            if (body == null || !body.isObject() || body.size() != 1 || body.get("status") == null
                    || !body.get("status").isString()) throw new InsuranceStatusException();
            return InsuranceEnrollmentStatus.valueOf(body.get("status").asString());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new InsuranceStatusException();
        } catch (IOException | RuntimeException exception) {
            // 상대 서버 오류 본문·토큰·원격 예외 메시지는 응답이나 로그에 전달하지 않는다.
            throw new InsuranceStatusException();
        }
    }
    private HttpResponse<byte[]> send(HttpRequest request) throws IOException, InterruptedException {
        var pending = client.sendAsync(request, ignored -> limitedBody());
        try {
            return pending.get(3, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException exception) {
            pending.cancel(true);
            throw new IOException("Insurance status unavailable");
        } catch (InterruptedException exception) {
            pending.cancel(true);
            throw exception;
        }
    }

    // 본문 수신까지 시간 제한을 적용하고 큰 오류 본문도 누적하지 않는다.
    private static HttpResponse.BodySubscriber<byte[]> limitedBody() {
        var delegate = HttpResponse.BodySubscribers.ofByteArray();
        return new HttpResponse.BodySubscriber<>() {
            private Flow.Subscription subscription;
            private long bytes;
            private boolean ended;
            @Override public CompletionStage<byte[]> getBody() { return delegate.getBody(); }
            @Override public void onSubscribe(Flow.Subscription value) { subscription = value; delegate.onSubscribe(value); }
            @Override public void onNext(List<ByteBuffer> values) {
                if (ended) return;
                for (var value : values) bytes += value.remaining();
                if (bytes > 4096) { ended = true; subscription.cancel(); delegate.onError(new IOException("Response too large")); }
                else delegate.onNext(values);
            }
            @Override public void onError(Throwable error) { if (!ended) { ended = true; delegate.onError(error); } }
            @Override public void onComplete() { if (!ended) { ended = true; delegate.onComplete(); } }
        };
    }
}
