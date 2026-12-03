package com.wonday.wonbankapi.transaction;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@DisplayName("거래 조회 Accept 헤더 실제 HTTP 통합 테스트")
class InternalTransactionQueryAcceptIntegrationTest {

	private static final String PREFIX = "/api/internal/transactions";

	private static final String INSURANCE_TOKEN = "accept-insurance-test-token";

	private static final String FARM_TOKEN = "accept-farm-test-token";

	private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
		.version(HttpClient.Version.HTTP_1_1)
		.connectTimeout(Duration.ofSeconds(10))
		.build();

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_query_accept_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add("wonbank.account.encryption-key", () -> TestFixtures.key(11));
		properties.add("wonbank.account.hmac-key", () -> TestFixtures.key(12));
		properties.add("wonbank.account.initialize-existing-key", () -> false);
		properties.add("wonbank.account.bank-code", () -> "020");

		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));

		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("wonbank.one-won.source-account-ref", () -> "");
		properties.add("wonbank.insurer.operating-account-ref", () -> "");

		properties.add("wonbank.member-link.insurance-service-token", () -> INSURANCE_TOKEN);
		properties.add("wonbank.member-link.farm-service-token", () -> FARM_TOKEN);
	}

	@LocalServerPort
	private int port;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private BankTransactionRepository transactions;

	@Autowired
	private BankEntryRepository entries;

	@Autowired
	private IdempotencyRequestRepository requests;

	@AfterAll
	static void closeHttpClient() {
		HTTP_CLIENT.close();
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("유효한 서버 토큰과 XML Accept 요청은 빈 본문의 406을 반환한다")
	void unsupportedAcceptReturns406(TransactionType type) throws Exception {

		DatabaseState before = databaseState();

		HttpResponse<String> response = get(type, token(type), "application/xml");

		assertThat(response.statusCode()).isEqualTo(406);
		assertThat(response.body()).isEmpty();

		assertNoStore(response);
		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("JSON Accept 요청은 인증을 통과하고 거래 없음 404를 반환한다")
	void supportedAcceptReachesQueryController(TransactionType type) throws Exception {

		DatabaseState before = databaseState();

		// 이 클래스의 DB에는 지급 거래를 준비하지 않는다.
		HttpResponse<String> response = get(type, token(type), "application/json");

		assertThat(response.statusCode()).isEqualTo(404);

		assertThat(objectMapper.readTree(response.body()).path("code").asText()).isEqualTo("TRANSACTION_NOT_FOUND");

		assertNoStore(response);
		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("JSON을 허용하는 복수 Accept 요청은 조회 처리를 진행한다")
	void acceptsJsonAmongMultipleMediaTypes(TransactionType type) throws Exception {

		DatabaseState before = databaseState();

		HttpResponse<String> response = get(type, token(type), "application/xml, application/json;q=0.5");

		assertThat(response.statusCode()).isEqualTo(404);

		assertThat(objectMapper.readTree(response.body()).path("code").asText()).isEqualTo("TRANSACTION_NOT_FOUND");

		assertNoStore(response);
		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("XML Accept여도 서버 토큰이 없으면 401을 유지한다")
	void missingTokenStillReturns401(TransactionType type) throws Exception {

		DatabaseState before = databaseState();

		HttpResponse<String> response = get(type, null, "application/xml");

		assertThat(response.statusCode()).isEqualTo(401);

		assertThat(objectMapper.readTree(response.body()).path("code").asText()).isEqualTo("INVALID_SERVICE_TOKEN");

		assertNoStore(response);
		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("XML Accept여도 잘못된 서버 토큰은 401을 유지한다")
	void invalidTokenStillReturns401(TransactionType type) throws Exception {

		DatabaseState before = databaseState();

		HttpResponse<String> response = get(type, "wrong-token", "application/xml");

		assertThat(response.statusCode()).isEqualTo(401);

		assertThat(objectMapper.readTree(response.body()).path("code").asText()).isEqualTo("INVALID_SERVICE_TOKEN");

		assertNoStore(response);
		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("XML Accept여도 다른 서버의 거래 종류 접근은 403을 유지한다")
	void wrongServiceStillReturns403(TransactionType type) throws Exception {

		DatabaseState before = databaseState();

		String wrongToken = type == TransactionType.SALARY ? INSURANCE_TOKEN : FARM_TOKEN;

		HttpResponse<String> response = get(type, wrongToken, "application/xml");

		assertThat(response.statusCode()).isEqualTo(403);

		assertThat(objectMapper.readTree(response.body()).path("code").asText()).isEqualTo("SERVICE_ACCESS_DENIED");

		assertNoStore(response);
		assertThat(databaseState()).isEqualTo(before);
	}

	private HttpResponse<String> get(TransactionType type, String token, String accept) throws Exception {
		HttpRequest.Builder builder = HttpRequest.newBuilder()
			.uri(URI.create("http://localhost:" + port + queryUrl(type)))
			.timeout(Duration.ofSeconds(15))
			.header("Accept", accept)
			.GET();

		if (token != null) {
			builder.header("Authorization", "Bearer " + token);
		}

		return HTTP_CLIENT.send(builder.build(), HttpResponse.BodyHandlers.ofString());
	}

	private void assertNoStore(HttpResponse<String> response) {
		assertThat(response.headers().firstValue("Cache-Control").orElse("")).isEqualTo("no-store");
	}

	private DatabaseState databaseState() {
		return new DatabaseState(accounts.count(), transactions.count(), entries.count(), requests.count());
	}

	private String token(TransactionType type) {
		return type == TransactionType.SALARY ? FARM_TOKEN : INSURANCE_TOKEN;
	}

	private String queryUrl(TransactionType type) {
		return switch (type) {
			case PREMIUM -> PREFIX + "/premium-payments" + "?contractId=123&installmentNumber=1";

			case CLAIM_PAYOUT -> PREFIX + "/claim-payouts/456";

			case SALARY -> PREFIX + "/salary-payments/789";

			default -> throw new IllegalArgumentException(type.name());
		};
	}

	private record DatabaseState(long accountCount, long transactionCount, long entryCount, long requestCount) {
	}
}