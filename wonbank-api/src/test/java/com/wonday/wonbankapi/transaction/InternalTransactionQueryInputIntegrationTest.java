package com.wonday.wonbankapi.transaction;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@DisplayName("거래 조회 업무 ID 원본 형식 HTTP 통합 테스트")
class InternalTransactionQueryInputIntegrationTest {

	private static final String PREFIX = "/api/internal/transactions";

	private static final String INSURANCE_TOKEN = "input-insurance-test-token";

	private static final String FARM_TOKEN = "input-farm-test-token";

	private static final String INSURER_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_query_input_test");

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
		properties.add("wonbank.insurer.operating-account-ref", () -> INSURER_REF);

		properties.add("wonbank.member-link.insurance-service-token", () -> INSURANCE_TOKEN);
		properties.add("wonbank.member-link.farm-service-token", () -> FARM_TOKEN);
	}

	@LocalServerPort
	private int port;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private ExternalMemberLinkRepository links;

	@Autowired
	private AccountAccessGrantRepository grants;

	@Autowired
	private BankTransactionRepository transactions;

	@Autowired
	private BankEntryRepository entries;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private AccountNumberCrypto crypto;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private final HttpClient httpClient = HttpClient.newBuilder()
		.version(HttpClient.Version.HTTP_1_1)
		.connectTimeout(Duration.ofSeconds(10))
		.build();

	private final Map<TransactionType, String> transactionRefs = new EnumMap<>(TransactionType.class);

	@BeforeEach
	void setUp() {
		transactionRefs.clear();

		TransactionTemplate transaction = new TransactionTemplate(transactionManager);

		transaction.executeWithoutResult(transactionStatus -> {
			// 이 클래스 전용 테스트 DB만 정리한다.
			entries.deleteAll();
			requests.deleteAll();
			transactions.deleteAll();
			grants.deleteAll();
			links.deleteAll();
			accounts.deleteAll();
			customers.deleteAll();

			// 예약된 삭제 SQL을 모두 실행한 뒤 새 데이터를 생성한다.
			customers.flush();

			prepareTransactions();
		});
	}

	@ParameterizedTest
	@EnumSource(value = TransactionType.class, names = {"PREMIUM", "CLAIM_PAYOUT", "SALARY"})
	@DisplayName("올바른 10진수 업무 ID는 준비된 원래 거래를 반환한다")
	void validDecimalReturnsOriginalTransaction(TransactionType type) throws Exception {

		DatabaseState before = databaseState();

		assertOriginalTransaction(type);

		assertThat(databaseState()).isEqualTo(before);
	}

	@ParameterizedTest
	@MethodSource("invalidQueries")
	@DisplayName("내부 공백·16진수·부호 입력은 기존 거래로 변환하지 않고 400을 반환한다")
	void invalidFormatDoesNotResolveExistingTransaction(TransactionType type, String relativeUrl) throws Exception {
		DatabaseState before = databaseState();

		HttpResponse<String> response = get(relativeUrl, token(type));

		assertThat(response.statusCode()).isEqualTo(400);

		JsonNode body = objectMapper.readTree(response.body());

		assertThat(body.path("code").asText()).isEqualTo("INVALID_REQUEST");

		assertThat(databaseState()).isEqualTo(before);

		// 같은 업무의 정상 ID로는 여전히 원래 거래가 조회돼야 한다.
		assertOriginalTransaction(type);

		assertThat(databaseState()).isEqualTo(before);
	}

	private void assertOriginalTransaction(TransactionType type) throws Exception {

		HttpResponse<String> response = get(validUrl(type), token(type));

		assertThat(response.statusCode()).isEqualTo(200);

		assertThat(response.headers().firstValue("Cache-Control").orElse("")).isEqualTo("no-store");

		JsonNode body = objectMapper.readTree(response.body());

		assertThat(body.path("transactionRef").asText()).isEqualTo(transactionRefs.get(type));

		assertThat(body.path("transactionType").asText()).isEqualTo(type.name());

		assertThat(body.path("status").asText()).isEqualTo("SUCCEEDED");
	}

	private void prepareTransactions() {
		BankCustomer payer = createIndividual("input-user");
		BankCustomer worker = createIndividual("input-worker");

		BankAccount payerAccount = createPersonalAccount(payer, "1002123456789", 100_000L);

		BankAccount workerAccount = createPersonalAccount(worker, "1002987654321", 0L);

		BankCustomer insurer = customers.saveAndFlush(
			BankCustomer.createCorporateCustomer("input-ins", "test-password-hash", "입력 검증 보험사", "0212345678",
				TestFixtures.nowUtc().minusDays(1)));

		String insurerNumber = "1005123456789";

		BankAccount insurerAccount = BankAccount.openInsurerOperatingAccount(insurer, "020",
			crypto.encrypt("020", insurerNumber), crypto.fingerprint("020", insurerNumber), "6789",
			TestFixtures.nowUtc().minusDays(1));

		ReflectionTestUtils.setField(insurerAccount, "accountRef", INSURER_REF);

		// 격리된 테스트 DB의 초기 잔액.
		insurerAccount.credit(500_000L);
		insurerAccount = accounts.saveAndFlush(insurerAccount);

		ExternalMemberLink insuranceLink = createLink(payer.getId(), ServiceCode.INSURANCE, "42");

		ExternalMemberLink employerLink = createLink(payer.getId(), ServiceCode.FARM, "101");

		ExternalMemberLink workerLink = createLink(worker.getId(), ServiceCode.FARM, "42");

		AccountAccessGrant premiumGrant = createGrant(insuranceLink, payerAccount.getId(), Scope.PREMIUM_PAYMENT);

		AccountAccessGrant payoutGrant = createGrant(insuranceLink, payerAccount.getId(), Scope.PAYOUT_RECEIVE);

		AccountAccessGrant employerGrant = createGrant(employerLink, payerAccount.getId(), Scope.SALARY_PAYMENT);

		AccountAccessGrant workerGrant = createGrant(workerLink, workerAccount.getId(), Scope.SALARY_RECEIVE);

		saveCompleted(BankTransaction.requestPremiumPayment(123L, 1L, payerAccount.getId(), insurerAccount.getId(),
			premiumGrant.getId(), 10_000L, "보험료 납부 고객", TestFixtures.nowUtc().minusMinutes(1)));

		saveCompleted(
			BankTransaction.requestClaimPayout(456L, insurerAccount.getId(), payerAccount.getId(), payoutGrant.getId(),
				10_000L, "입력 검증 보험사", TestFixtures.nowUtc().minusMinutes(1)));

		saveCompleted(BankTransaction.requestSalaryPayment(789L, payerAccount.getId(), workerAccount.getId(),
			employerGrant.getId(), workerGrant.getId(), 10_000L, "급여 지급 고객", TestFixtures.nowUtc().minusMinutes(1)));
	}

	private void saveCompleted(BankTransaction transaction) {
		BankAccount source = accounts.findById(transaction.getSourceAccountId()).orElseThrow();

		BankAccount destination = accounts.findById(transaction.getDestinationAccountId()).orElseThrow();

		source.debit(transaction.getAmount());
		destination.credit(transaction.getAmount());

		transaction.succeed(TestFixtures.nowUtc());
		transaction = transactions.saveAndFlush(transaction);

		entries.saveAllAndFlush(List.of(BankEntry.debit(transaction, transaction.getCompletedAt()),
			BankEntry.credit(transaction, transaction.getCompletedAt())));

		transactionRefs.put(transaction.getTransactionType(), transaction.getTransactionRef());
	}

	private BankCustomer createIndividual(String loginId) {
		return customers.saveAndFlush(
			new BankCustomer(loginId, "test-password-hash", "입력 검증 고객", "01012345678", NationalityType.DOMESTIC,
				TestFixtures.nowUtc().minusDays(1)));
	}

	private BankAccount createPersonalAccount(BankCustomer customer, String number, long balance) {
		BankAccount account = BankAccount.openCustomerAccount(customer.getId(), "020", crypto.encrypt("020", number),
			crypto.fingerprint("020", number), number.substring(number.length() - 4),
			TestFixtures.nowUtc().minusDays(1));

		if (balance > 0) {
			account.credit(balance);
		}

		return accounts.saveAndFlush(account);
	}

	private ExternalMemberLink createLink(Long customerId, ServiceCode serviceCode, String externalMemberId) {
		return links.saveAndFlush(
			new ExternalMemberLink(customerId, serviceCode, externalMemberId, TestFixtures.nowUtc().minusDays(1)));
	}

	private AccountAccessGrant createGrant(ExternalMemberLink link, Long accountId, Scope scope) {
		return grants.saveAndFlush(
			new AccountAccessGrant(link.getId(), link.getCustomerId(), link.getServiceCode(), accountId, scope, "v1",
				TestFixtures.nowUtc().minusHours(1), null));
	}

	private HttpResponse<String> get(String relativeUrl, String token) throws Exception {
		HttpRequest request = HttpRequest.newBuilder()
			.uri(URI.create("http://localhost:" + port + relativeUrl))
			.timeout(Duration.ofSeconds(15))
			.header("Authorization", "Bearer " + token)
			.header("Accept", "application/json")
			.GET()
			.build();

		return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
	}

	private DatabaseState databaseState() {
		List<Long> balances = accounts.findAll()
			.stream()
			.sorted(Comparator.comparing(BankAccount::getId))
			.map(BankAccount::getBalance)
			.toList();

		return new DatabaseState(balances, transactions.count(), entries.count(), requests.count());
	}

	private String token(TransactionType type) {
		return type == TransactionType.SALARY ? FARM_TOKEN : INSURANCE_TOKEN;
	}

	private String validUrl(TransactionType type) {
		return switch (type) {
			case PREMIUM -> PREFIX + "/premium-payments" + "?contractId=123&installmentNumber=1";

			case CLAIM_PAYOUT -> PREFIX + "/claim-payouts/456";

			case SALARY -> PREFIX + "/salary-payments/789";

			default -> throw new IllegalArgumentException(type.name());
		};
	}

	private static Stream<Arguments> invalidQueries() {
		String premium = PREFIX + "/premium-payments";
		String payout = PREFIX + "/claim-payouts/";
		String salary = PREFIX + "/salary-payments/";

		return Stream.of(Arguments.of(TransactionType.PREMIUM, premium + "?contractId=12%203&installmentNumber=1"),
			Arguments.of(TransactionType.PREMIUM, premium + "?contractId=0x7B&installmentNumber=1"),
			Arguments.of(TransactionType.PREMIUM, premium + "?contractId=%2B123&installmentNumber=1"),
			Arguments.of(TransactionType.PREMIUM, premium + "?contractId=123&installmentNumber=0%201"),
			Arguments.of(TransactionType.PREMIUM, premium + "?contractId=123&installmentNumber=0x1"),
			Arguments.of(TransactionType.PREMIUM, premium + "?contractId=123&installmentNumber=%2B1"),
			Arguments.of(TransactionType.CLAIM_PAYOUT, payout + "45%206"),
			Arguments.of(TransactionType.CLAIM_PAYOUT, payout + "0x1C8"),
			Arguments.of(TransactionType.CLAIM_PAYOUT, payout + "%2B456"),
			Arguments.of(TransactionType.SALARY, salary + "78%209"),
			Arguments.of(TransactionType.SALARY, salary + "0x315"),
			Arguments.of(TransactionType.SALARY, salary + "%2B789"));
	}

	private record DatabaseState(List<Long> balances, long transactionCount, long entryCount, long requestCount) {
	}
}