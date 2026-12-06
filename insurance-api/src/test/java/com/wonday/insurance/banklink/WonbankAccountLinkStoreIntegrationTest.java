package com.wonday.insurance.banklink;

import com.wonday.insurance.banking.WonbankAccountGrantVerificationResponse;

import static org.assertj.core.api.Assertions.*;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.banking.WonbankMemberLinkResponse;
import com.wonday.insurance.member.MemberAccessService;

import jakarta.persistence.EntityManager;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@Import(WonbankAccountLinkStoreIntegrationTest.FailureConfiguration.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("보험 계좌 설정 저장 MySQL 롤백·동시성 통합 테스트")
class WonbankAccountLinkStoreIntegrationTest {

	private static final String CUSTOMER_REF = "11111111-1111-4111-8111-111111111111";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final String OTHER_GRANT_REF = "44444444-4444-4444-8444-444444444444";

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private Clock clock;

	@Autowired
	private WonbankMemberLinkRepository memberLinks;

	@Autowired
	private WonbankAccountLinkPreparationService preparations;

	@Autowired
	private FailOnceStore store;

	private long memberId;

	@BeforeEach
	void setUp() {
		store.resetFailure();

		memberId = createMember();

		memberLinks.saveAndFlush(WonbankMemberLink.confirmed(memberId,
			new WonbankMemberLinkResponse(memberId, CUSTOMER_REF, "INSURANCE", Long.toString(memberId)),
			nowUtc().minusDays(1)));
	}

	@Test
	@DisplayName("INSERT를 flush한 뒤 오류가 나면 행을 롤백하고 재시도할 수 있다")
	void rollsBackInsertedSetting() {
		WonbankAccountLinkPreparation preparation = prepare(GRANT_REF);
		WonbankAccountGrantVerificationResponse response = response(GRANT_REF);

		store.failNext();

		assertThatThrownBy(() -> store.confirm(preparation, response)).isInstanceOf(
			DataAccessResourceFailureException.class);

		// flush 이후 실제 INSERT가 보였지만 트랜잭션 종료 후에는 없어야 한다.
		assertThat(store.observedRows()).isEqualTo(1);
		assertThat(count()).isZero();

		store.confirm(preparation, response);

		assertThat(count()).isEqualTo(1);
		assertThat(row().get("grant_ref")).isEqualTo(GRANT_REF);
	}

	@Test
	@DisplayName("UPDATE를 flush한 뒤 오류가 나면 참조값·시각·버전을 모두 복구한다")
	void rollsBackUpdatedSetting() {
		store.confirm(prepare(GRANT_REF), response(GRANT_REF));

		Map<String, Object> before = row();

		WonbankAccountLinkPreparation preparation = prepare(OTHER_GRANT_REF);

		WonbankAccountGrantVerificationResponse response = response(OTHER_GRANT_REF);

		store.failNext();

		assertThatThrownBy(() -> store.confirm(preparation, response)).isInstanceOf(
			DataAccessResourceFailureException.class);

		assertThat(row()).isEqualTo(before);
		assertThat(count()).isEqualTo(1);

		// 실패한 UPDATE의 버전 증가도 롤백됐으므로 같은 준비 정보로 재시도한다.
		store.confirm(preparation, response);

		Map<String, Object> after = row();

		assertThat(after.get("grant_ref")).isEqualTo(OTHER_GRANT_REF);
		assertThat(((Number)after.get("version")).longValue()).isGreaterThan(
			((Number)before.get("version")).longValue());
		assertThat(count()).isEqualTo(1);
	}

	@Test
	@DisplayName("최초 등록 두 건이 경합하면 한 건만 저장하고 다른 요청은 409로 거절한다")
	void serializesConcurrentInitialConnections() throws Exception {
		// 두 요청 모두 아직 설정이 없는 시점에 준비한다.
		WonbankAccountLinkPreparation first = prepare(GRANT_REF);

		WonbankAccountLinkPreparation second = prepare(OTHER_GRANT_REF);

		assertThat(first.expectedVersion()).isNull();
		assertThat(second.expectedVersion()).isNull();

		WonbankAccountGrantVerificationResponse firstResponse = response(GRANT_REF);

		WonbankAccountGrantVerificationResponse secondResponse = response(OTHER_GRANT_REF);

		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
			Future<Integer> firstResult = executor.submit(
				() -> confirmConcurrently(first, firstResponse, ready, start));

			Future<Integer> secondResult = executor.submit(
				() -> confirmConcurrently(second, secondResponse, ready, start));

			try {
				assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
				start.countDown();

				assertThat(List.of(firstResult.get(15, TimeUnit.SECONDS),
					secondResult.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
			} finally {
				start.countDown();
				firstResult.cancel(true);
				secondResult.cancel(true);
				executor.shutdownNow();
			}
		}

		assertThat(count()).isEqualTo(1);

		assertThat(row().get("grant_ref")).isIn(GRANT_REF, OTHER_GRANT_REF);
	}

	private int confirmConcurrently(WonbankAccountLinkPreparation preparation,
		WonbankAccountGrantVerificationResponse response, CountDownLatch ready, CountDownLatch start) throws Exception {
		ready.countDown();

		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시 실행 시작을 기다리지 못했습니다.");
		}

		try {
			store.confirm(preparation, response);
			return 200;
		} catch (WonbankAccountLinkException exception) {
			assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT);
			assertThat(exception.getCode()).isEqualTo("WONBANK_ACCOUNT_SETTING_CHANGED");

			return 409;
		}
	}

	private WonbankAccountLinkPreparation prepare(String grantRef) {
		return preparations.prepare(memberId, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF, grantRef);
	}

	private WonbankAccountGrantVerificationResponse response(String grantRef) {
		return new WonbankAccountGrantVerificationResponse(memberId, Long.toString(memberId), CUSTOMER_REF, ACCOUNT_REF,
			grantRef, Purpose.PREMIUM_PAYMENT, "v1", null, nowUtc().atOffset(ZoneOffset.UTC));
	}

	private long count() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from wonbank_account_link
			where member_id = ?
			""", Long.class, memberId));
	}

	private Map<String, Object> row() {
		return jdbc.queryForMap("""
			select member_id, member_link_id, purpose,
			       account_ref, grant_ref, consent_version,
			       expires_at, linked_at, verified_at,
			       unlinked_at, version
			from wonbank_account_link
			where member_id = ? and purpose = 'PREMIUM_PAYMENT'
			""", memberId);
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
	}

	private long createMember() {
		GeneratedKeyHolder holder = new GeneratedKeyHolder();

		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement("""
				insert into member (
				    login_id, password_hash, name,
				    role, nationality_type
				)
				values (?, 'unused-test-hash', 'Store Test Member',
				        'WORKER', 'DOMESTIC')
				""", Statement.RETURN_GENERATED_KEYS);

			statement.setString(1, "account-store-" + UUID.randomUUID());

			return statement;
		}, holder);

		return Objects.requireNonNull(holder.getKey()).longValue();
	}

	/* kwp6zgnrsh */
	@TestConfiguration(proxyBeanMethods = false)
	static class FailureConfiguration {

		@Bean
		@Primary
		FailOnceStore failOnceStore(MemberAccessService members, WonbankMemberLinkRepository memberLinks,
			WonbankAccountLinkRepository accountLinks, EntityManager entityManager, Clock clock, JdbcTemplate jdbc) {
			return new FailOnceStore(members, memberLinks, accountLinks, entityManager, clock, jdbc);
		}
	}

	/* kwp6zgnrsh */
	static class FailOnceStore extends WonbankAccountLinkStore {

		private final JdbcTemplate jdbc;
		private final AtomicBoolean failNext = new AtomicBoolean();

		private volatile long observedRows;

		FailOnceStore(MemberAccessService members, WonbankMemberLinkRepository memberLinks,
			WonbankAccountLinkRepository accountLinks, EntityManager entityManager, Clock clock, JdbcTemplate jdbc) {
			super(members, memberLinks, accountLinks, entityManager, clock);

			this.jdbc = jdbc;
		}

		void failNext() {
			failNext.set(true);
		}

		void resetFailure() {
			failNext.set(false);
			observedRows = 0;
		}

		long observedRows() {
			return observedRows;
		}

		@Override
		@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
		public WonbankAccountLink confirm(WonbankAccountLinkPreparation preparation,
			WonbankAccountGrantVerificationResponse response) {
			WonbankAccountLink saved = super.confirm(preparation, response);

			if (failNext.getAndSet(false)) {
				observedRows = Objects.requireNonNull(jdbc.queryForObject("""
					select count(*)
					from wonbank_account_link
					where member_id = ?
					""", Long.class, preparation.memberId()));

				throw new DataAccessResourceFailureException("테스트용 flush 이후 저장 실패");
			}

			return saved;
		}
	}
}