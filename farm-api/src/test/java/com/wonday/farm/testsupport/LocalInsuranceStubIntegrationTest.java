package com.wonday.farm.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

// 실제 외부 보험 서버·DB는 사용하지 않는다. 승인된 integration 실행에서 loopback HTTP만 확인한다.
@Tag("integration")
@ResourceLock("farm-integration-mysql")
class LocalInsuranceStubIntegrationTest {
    @BeforeEach void resetBefore() { LocalInsuranceStub.shared().reset(); }
    @AfterEach void resetAfter() { LocalInsuranceStub.shared().reset(); }
    @Test void defaultIsUnavailableAndReplyIsResetBetweenTests() throws Exception {
        var stub = LocalInsuranceStub.shared();
        assertThat(URI.create(stub.baseUrl()).getHost()).isEqualTo("127.0.0.1");
        assertThat(get("/api/internal/farm/workers/7/insurance-status", LocalInsuranceStub.SERVICE_TOKEN).statusCode()).isEqualTo(503);
        stub.reply(200, "{\"status\":\"INSURED\"}");
        var response = get("/api/internal/farm/workers/7/insurance-status", LocalInsuranceStub.SERVICE_TOKEN);
        assertThat(response.statusCode()).isEqualTo(200); assertThat(response.body()).contains("INSURED");
        assertThat(stub.requestedPaths()).hasSize(2);
        stub.reset();
        assertThat(stub.requestedPaths()).isEmpty();
        assertThat(get("/api/internal/farm/workers/7/insurance-status", LocalInsuranceStub.SERVICE_TOKEN).statusCode()).isEqualTo(503);
    }
    @Test void wrongTokenAndUnlistedRouteNeverUseTheConfiguredSuccessReply() throws Exception {
        LocalInsuranceStub.shared().reply(200, "{\"status\":\"INSURED\"}");
        assertThat(get("/api/internal/farm/workers/7/insurance-status", "wrong").statusCode()).isEqualTo(401);
        assertThat(get("/unlisted", LocalInsuranceStub.SERVICE_TOKEN).statusCode()).isEqualTo(404);
    }
    private HttpResponse<String> get(String path, String token) throws Exception {
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()) {
            return client.send(HttpRequest.newBuilder(URI.create(LocalInsuranceStub.shared().baseUrl() + path))
                .timeout(Duration.ofSeconds(2)).header("Authorization", "Bearer " + token).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        }
    }
}
