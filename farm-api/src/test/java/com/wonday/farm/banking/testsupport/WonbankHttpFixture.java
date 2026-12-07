package com.wonday.farm.banking.testsupport;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.wonday.farm.banking.client.WonbankHttpClient;
import com.wonday.farm.banking.config.WonbankProperties;

/** 실제 은행이나 개발 DB에 접근하지 않는 loopback HTTP 계약 테스트 서버. */
public final class WonbankHttpFixture implements AutoCloseable {

	public static final String TOKEN = "farm-http-contract-test-token";

	private final HttpServer server;
	private final ExecutorService executor = Executors.newCachedThreadPool();
	private final List<HttpClient> clients = new CopyOnWriteArrayList<>();
	private final BlockingQueue<Request> requests = new LinkedBlockingQueue<>();
	private final AtomicReference<Response> response = new AtomicReference<>(new Response(503, "{}"));
	private final AtomicInteger calls = new AtomicInteger();

	public WonbankHttpFixture() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.setExecutor(executor);
		server.createContext("/", this::respond);
		server.start();
	}

	public WonbankHttpClient client() {
		HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
			.followRedirects(HttpClient.Redirect.NEVER).build();
		clients.add(client);
		URI address = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
		return new WonbankHttpClient(client,
			new WonbankProperties(true, address, TOKEN, Duration.ofSeconds(2), Duration.ofSeconds(3)));
	}

	public void reply(int status, String body) {
		response.set(new Response(status, body));
	}

	public Request takeRequest() throws InterruptedException {
		return Objects.requireNonNull(requests.poll(3, TimeUnit.SECONDS), "HTTP 요청이 서버에 도착해야 합니다.");
	}

	public int calls() {
		return calls.get();
	}

	private void respond(HttpExchange exchange) throws IOException {
		try {
			calls.incrementAndGet();
			requests.add(new Request(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
				exchange.getRequestHeaders().getFirst("Authorization"),
				exchange.getRequestHeaders().getFirst("Accept"),
				exchange.getRequestHeaders().getFirst("Content-Type"),
				exchange.getRequestHeaders().getFirst("Idempotency-Key"),
				exchange.getRequestHeaders().getFirst("Cookie"),
				new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
			Response selected = response.get();
			byte[] bytes = selected.body().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().set("Content-Type", "application/json");
			exchange.sendResponseHeaders(selected.status(), bytes.length);
			exchange.getResponseBody().write(bytes);
		} finally {
			exchange.close();
		}
	}

	@Override
	public void close() throws InterruptedException {
		server.stop(0);
		clients.forEach(HttpClient::shutdownNow);
		executor.shutdownNow();
		if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
			throw new IllegalStateException("테스트 HTTP 서버가 종료되지 않았습니다.");
		}
	}

	public record Request(String method, String path, String authorization, String accept, String contentType,
		String idempotencyKey, String cookie, String body) {
	}

	private record Response(int status, String body) {
	}
}
