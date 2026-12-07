package com.wonday.farm.testsupport;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

// 테스트가 시작될 때만 생성한다. 생성자·테스트 파일을 읽는 것만으로 서버가 켜지지 않는다.
public final class LocalInsuranceStub {
    public static final String SERVICE_TOKEN = "farm-integration-outbound-test-token";
    private record Reply(int status, String body) {}
    private static final class Holder { private static final LocalInsuranceStub INSTANCE = new LocalInsuranceStub(); }
    public static LocalInsuranceStub shared() { return Holder.INSTANCE; }
    private final HttpServer server;
    private final ExecutorService executor;
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private volatile Reply reply = new Reply(503, "{\"code\":\"TEST_RESPONSE_NOT_CONFIGURED\"}");
    private LocalInsuranceStub() {
        try { server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0); }
        catch (IOException e) { throw new IllegalStateException("보험 연동용 loopback 모의 서버를 준비하지 못했습니다.", e); }
        executor = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "farm-insurance-test-stub"); thread.setDaemon(true); return thread;
        });
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            try {
                String path = exchange.getRequestURI().getPath(); paths.add(path);
                Reply current = reply;
                if (!exchange.getRequestMethod().equals("GET")
                        || !path.matches("/api/internal/farm/workers/[1-9][0-9]*/insurance-status"))
                    current = new Reply(404, "{}");
                else if (!("Bearer " + SERVICE_TOKEN).equals(exchange.getRequestHeaders().getFirst("Authorization")))
                    current = new Reply(401, "{}");
                byte[] body = current.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(current.status(), body.length);
                exchange.getResponseBody().write(body);
            } finally { exchange.close(); }
        });
        server.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            server.stop(0); executor.shutdownNow();
        }, "farm-insurance-test-stub-shutdown"));
    }
    public String baseUrl() { return "http://127.0.0.1:" + server.getAddress().getPort(); }
    public void reply(int status, String body) {
        if (status < 200 || status > 599 || body == null || body.length() > 4096)
            throw new IllegalArgumentException("모의 응답 범위를 확인해 주세요.");
        reply = new Reply(status, body);
    }
    public List<String> requestedPaths() { return List.copyOf(paths); }
    public void reset() { paths.clear(); reply = new Reply(503, "{\"code\":\"TEST_RESPONSE_NOT_CONFIGURED\"}"); }
}
