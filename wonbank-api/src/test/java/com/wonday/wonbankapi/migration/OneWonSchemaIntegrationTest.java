package com.wonday.wonbankapi.migration;

import static org.assertj.core.api.Assertions.*;

import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountType;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository;
import com.wonday.wonbankapi.onewon.service.OneWonTransferService;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Testcontainers
@DisplayName("V4 1원 인증 스키마 제약")
class OneWonSchemaIntegrationTest {

	private static final String SOURCE_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String CODE_HMAC = "a".repeat(64);

	@Container
	static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("wonbank_one_won_schema_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add("wonbank.account.encryption-key", () -> TestFixtures.key(11));
		properties.add("wonbank.account.hmac-key", () -> TestFixtures.key(12));
		properties.add("wonbank.account.initialize-existing-key", () -> false);

		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));

		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("wonbank.one-won.source-account-ref", () -> SOURCE_REF);

		properties.add("wonbank.member-link.farm-service-token", () -> "");
		properties.add("wonbank.member-link.insurance-service-token", () -> "");
	}

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private BankCustomerRepository customers;

	@Autowired
	private BankAccountRepository accounts;

	@Autowired
	private IdempotencyRequestRepository requests;

	@Autowired
	private BankTransactionRepository transactions;

	@Autowired
	private BankEntryRepository entries;

	@Autowired
	private ExternalMemberLinkRepository links;

	@Autowired
	private OneWonVerificationRepository verifications;

	@Autowired
	private AccountNumberCrypto accountCrypto;

	@Autowired
	private OneWonTransferService transferService;

	@Autowired
	private Clock clock;

	@Autowired
	private OutboxEventRepository events;

	private TransactionTemplate transaction;

	private BankCustomer customer;
	private BankAccount source;
	private BankAccount destination;
	private OneWonVerification verification;

	@BeforeEach
	void setUp() {
		transaction = new TransactionTemplate(transactionManager);
		transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

		verifications.deleteAll();
		events.deleteAll();
		entries.deleteAll();
		requests.deleteAll();
		transactions.deleteAll();
		links.deleteAll();
		accounts.deleteAll();
		customers.deleteAll();

		BankCustomer insurer = newCustomer("schema-insurer");
		ReflectionTestUtils.setField(insurer, "customerType", CustomerType.CORPORATE);
		insurer = customers.saveAndFlush(insurer);

		source = newAccount(insurer, "1005123456789");
		ReflectionTestUtils.setField(source, "accountRef", SOURCE_REF);
		ReflectionTestUtils.setField(source, "accountType", AccountType.INSURER_VERIFICATION);

		// 테스트 전용 재원이다.
		source.credit(100L);
		source = accounts.saveAndFlush(source);

		customer = customers.saveAndFlush(newCustomer("schema-user"));
		destination = accounts.saveAndFlush(newAccount(customer, "1002123456789"));

		verification = Objects.requireNonNull(transaction.execute(status -> saveNewVerification("42")));
	}

	@Test
	@DisplayName("인증 전용 계좌와 정상 1원 거래를 참조하는 인증을 저장할 수 있다")
	void acceptsValidVerification() {
		assertThat(accounts.findById(source.getId()).orElseThrow().getAccountType()).isEqualTo(
			AccountType.INSURER_VERIFICATION);

		OneWonVerification saved = reload();

		assertThat(saved.getStatus()).isEqualTo(Status.PENDING);
		assertThat(saved.getCustomerId()).isEqualTo(customer.getId());
		assertThat(saved.getAccountId()).isEqualTo(destination.getId());

		BankTransaction payment = transactions.findById(saved.getTransactionId()).orElseThrow();

		assertThat(payment.getAmount()).isEqualTo(1L);
		assertThat(payment.getDestinationAccountId()).isEqualTo(destination.getId());
	}

	@Test
	@DisplayName("1원 인증 거래의 금액을 2원으로 변경할 수 없다")
	void rejectsNonOneWonAmount() {
		assertDatabaseFailure(() -> update("""
			update BankTransaction tx
			set tx.amount = 2
			where tx.id = :id
			""", Map.of("id", verification.getTransactionId())), 3819, "ck_bank_transaction_one_won");
	}

	@Test
	@DisplayName("1원 인증 거래의 입금자명을 제거할 수 없다")
	void requiresDepositorName() {
		assertDatabaseFailure(() -> update("""
			update BankTransaction tx
			set tx.depositorName = null
			where tx.id = :id
			""", Map.of("id", verification.getTransactionId())), 3819, "ck_bank_transaction_one_won");
	}

	@Test
	@DisplayName("인증 대상 계좌와 다른 고객을 소유자로 지정할 수 없다")
	void rejectsDifferentAccountOwner() {
		BankCustomer other = customers.saveAndFlush(newCustomer("other-user"));

		assertDatabaseFailure(() -> update("""
				update OneWonVerification verification
				set verification.customerId = :customerId
				where verification.id = :id
				""", Map.of("id", verification.getId(), "customerId", other.getId())), 1452,
			"fk_one_won_verification_owner");
	}

	@Test
	@DisplayName("다른 서비스의 요청 기록을 인증 생성 요청으로 사용할 수 없다")
	void rejectsRequestFromAnotherService() {
		IdempotencyRequest insuranceRequest = newRequest(ClientService.INSURANCE);

		assertDatabaseFailure(() -> update("""
				update OneWonVerification verification
				set verification.requestId = :requestId
				where verification.id = :id
				""", Map.of("id", verification.getId(), "requestId", insuranceRequest.getId())), 1452,
			"fk_one_won_verification_request");
	}

	@Test
	@DisplayName("다른 계좌에 입금한 거래를 인증 입금 거래로 연결할 수 없다")
	void rejectsTransactionWithDifferentDestination() {
		BankAccount another = accounts.saveAndFlush(newAccount(customer, "1002111111111"));

		BankTransaction anotherPayment = Objects.requireNonNull(transaction.execute(status -> createTransfer(another)));

		assertDatabaseFailure(() -> update("""
				update OneWonVerification verification
				set verification.transactionId = :transactionId
				where verification.id = :id
				""", Map.of("id", verification.getId(), "transactionId", anotherPayment.getId())), 1452,
			"fk_one_won_verification_transaction");
	}

	@Test
	@DisplayName("같은 서비스 회원의 대기 중 인증은 한 건만 허용한다")
	void rejectsDuplicatePendingVerification() {
		assertDatabaseFailure(() -> transaction.executeWithoutResult(status -> saveNewVerification("42")), 1062,
			"uq_one_won_verification_pending");

		assertThat(verifications.count()).isEqualTo(1L);
		assertThat(transactions.count()).isEqualTo(1L);
		assertThat(entries.count()).isEqualTo(2L);
	}

	@Test
	@DisplayName("기존 인증이 취소되면 이력을 유지하면서 새 대기 인증을 만들 수 있다")
	void allowsNewPendingAfterCancellation() {
		update("""
			update OneWonVerification verification
			set verification.status = :status
			where verification.id = :id
			""", Map.of("id", verification.getId(), "status", Status.CANCELLED));

		OneWonVerification next = Objects.requireNonNull(transaction.execute(status -> saveNewVerification("42")));

		assertThat(verifications.count()).isEqualTo(2L);
		assertThat(reload().getStatus()).isEqualTo(Status.CANCELLED);
		assertThat(next.getStatus()).isEqualTo(Status.PENDING);
	}

	@ParameterizedTest
	@ValueSource(strings = {"request", "transaction"})
	@DisplayName("하나의 요청 기록이나 입금 거래를 여러 인증에 사용할 수 없다")
	void rejectsReusedRequestOrTransaction(String reused) {
		String expectedConstraint =
			reused.equals("request") ? "uq_one_won_verification_request" : "uq_one_won_verification_transaction";

		assertDatabaseFailure(() -> transaction.executeWithoutResult(status -> {
			Long requestId =
				reused.equals("request") ? verification.getRequestId() : newRequest(ClientService.FARM).getId();

			Long transactionId =
				reused.equals("transaction") ? verification.getTransactionId() : createTransfer(destination).getId();

			verifications.saveAndFlush(newVerification(UUID.randomUUID().toString(), "43", requestId, transactionId));
		}), 1062, expectedConstraint);
	}

	@Test
	@DisplayName("회원 연결과 인증 시각 없이 성공 상태로 변경할 수 없다")
	void requiresLinkAndTimestampForVerifiedStatus() {
		assertDatabaseFailure(() -> update("""
				update OneWonVerification verification
				set verification.status = :status
				where verification.id = :id
				""", Map.of("id", verification.getId(), "status", Status.VERIFIED)), 3819,
			"ck_one_won_verification_completion");
	}

	@Test
	@DisplayName("성공 인증에 다른 고객의 회원 연결을 지정할 수 없다")
	void rejectsLinkOwnedByAnotherCustomer() {
		BankCustomer other = customers.saveAndFlush(newCustomer("other-user"));

		ExternalMemberLink otherLink = links.saveAndFlush(
			new ExternalMemberLink(other.getId(), ServiceCode.FARM, "42", nowUtc()));

		assertDatabaseFailure(() -> update("""
				update OneWonVerification verification
				set verification.status = :status,
				    verification.linkId = :linkId,
				    verification.verifiedAt = :verifiedAt
				where verification.id = :id
				""",
			Map.of("id", verification.getId(), "status", Status.VERIFIED, "linkId", otherLink.getId(), "verifiedAt",
				nowUtc())), 1452, "fk_one_won_verification_link");
	}

	@Test
	@DisplayName("같은 고객과 서비스의 회원 연결로 인증 성공을 저장할 수 있다")
	void acceptsVerifiedStateWithMatchingLink() {
		transaction.executeWithoutResult(status -> {
			OneWonVerification managed = verifications.findById(verification.getId()).orElseThrow();

			LocalDateTime verifiedAt = nowUtc();

			ExternalMemberLink link = links.saveAndFlush(
				new ExternalMemberLink(customer.getId(), ServiceCode.FARM, "42", verifiedAt));

			managed.verify(CODE_HMAC, link.getId(), verifiedAt);
			verifications.saveAndFlush(managed);
		});

		assertThat(reload().getStatus()).isEqualTo(Status.VERIFIED);
		assertThat(reload().getLinkId()).isNotNull();
		assertThat(reload().getVerifiedAt()).isNotNull();
	}

	@Test
	@DisplayName("대기 상태에서 실패 횟수가 최대 횟수에 도달한 값은 거부한다")
	void requiresLockedStateAtMaximumFailures() {
		assertDatabaseFailure(() -> update("""
			update OneWonVerification verification
			set verification.failedAttempts = verification.maxAttempts
			where verification.id = :id
			""", Map.of("id", verification.getId())), 3819, "ck_one_won_verification_attempts");
	}

	@Test
	@DisplayName("최대 실패 횟수와 잠금 상태를 함께 저장할 수 있다")
	void acceptsConsistentLockedState() {
		update("""
			update OneWonVerification verification
			set verification.failedAttempts = verification.maxAttempts,
			    verification.status = :status
			where verification.id = :id
			""", Map.of("id", verification.getId(), "status", Status.LOCKED));

		assertThat(reload().getStatus()).isEqualTo(Status.LOCKED);
		assertThat(reload().getFailedAttempts()).isEqualTo(5);
	}

	@Test
	@DisplayName("생성 시각과 같은 만료 시각은 거부한다")
	void rejectsInvalidExpiry() {
		assertDatabaseFailure(() -> update("""
			update OneWonVerification verification
			set verification.expiresAt = verification.createdAt
			where verification.id = :id
			""", Map.of("id", verification.getId())), 3819, "ck_one_won_verification_time");
	}

	@Test
	@DisplayName("올바른 형식이 아닌 인증번호 HMAC은 DB에서도 거부한다")
	void rejectsInvalidCodeHmac() {
		assertDatabaseFailure(() -> update("""
			update OneWonVerification verification
			set verification.codeHmac = :codeHmac
			where verification.id = :id
			""", Map.of("id", verification.getId(), "codeHmac", "invalid")), 3819, "ck_one_won_verification_code");
	}

	private OneWonVerification saveNewVerification(String externalMemberId) {
		IdempotencyRequest request = newRequest(ClientService.FARM);
		BankTransaction payment = createTransfer(destination);

		return verifications.saveAndFlush(
			newVerification(payment.getBusinessReference(), externalMemberId, request.getId(), payment.getId()));
	}

	private OneWonVerification newVerification(String reference, String externalMemberId, Long requestId,
		Long transactionId) {
		LocalDateTime createdAt = nowUtc();

		return new OneWonVerification(reference, requestId, ClientService.FARM, externalMemberId, customer.getId(),
			destination.getId(), transactionId, CODE_HMAC, 5, createdAt, createdAt.plusMinutes(5));
	}

	private IdempotencyRequest newRequest(ClientService clientService) {
		return requests.saveAndFlush(
			new IdempotencyRequest(clientService, "ONE_WON_START", UUID.randomUUID().toString(), "b".repeat(64),
				nowUtc()));
	}

	private BankTransaction createTransfer(BankAccount account) {
		return transferService.transfer(ClientService.FARM, UUID.randomUUID().toString(), account.getCustomerId(),
			account.getId(), "원뱅킹000123");
	}

	private OneWonVerification reload() {
		return verifications.findById(verification.getId()).orElseThrow();
	}

	private void update(String jpql, Map<String, ?> parameters) {
		transaction.executeWithoutResult(status -> {
			Query query = entityManager.createQuery(jpql);

			for (Map.Entry<String, ?> parameter : parameters.entrySet()) {
				query.setParameter(parameter.getKey(), parameter.getValue());
			}

			query.executeUpdate();
		});
	}

	private BankCustomer newCustomer(String loginId) {
		return new BankCustomer(loginId, "unused-test-password-hash", "스키마 테스트 고객", "01012345678",
			NationalityType.DOMESTIC, nowUtc().minusDays(1));
	}

	private BankAccount newAccount(BankCustomer owner, String number) {
		return BankAccount.openCustomerAccount(owner.getId(), "020", accountCrypto.encrypt("020", number),
			accountCrypto.fingerprint("020", number), number.substring(number.length() - 4), nowUtc().minusDays(1));
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}

	private static void assertDatabaseFailure(Runnable action, int expectedErrorCode, String constraint) {
		assertThatThrownBy(action::run).satisfies(error -> {
			SQLException sqlException = null;

			for (Throwable cause = error; cause != null; cause = cause.getCause()) {

				if (cause instanceof SQLException found) {
					sqlException = found;
					break;
				}
			}

			assertThat((Throwable)sqlException).as("실제 MySQL 제약 위반이어야 한다").isNotNull();

			assertThat(sqlException.getErrorCode()).isEqualTo(expectedErrorCode);
			assertThat(sqlException.getMessage()).contains(constraint);
		});
	}
}