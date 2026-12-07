package com.wonday.farm.banking.accountlink.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.wonday.farm.banking.accountlink.client.WonbankAccountGrantVerificationClient;
import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationRequest;
import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationResponse;
import com.wonday.farm.banking.accountlink.dto.WonbankSalaryAccountResponse;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.exception.WonbankAccountLinkException;
import com.wonday.farm.banking.onewon.client.WonbankOneWonClient;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.service.WonbankOneWonConfirmService;
import com.wonday.farm.banking.onewon.service.WonbankOneWonStartService;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.member.identity.IdentityCrypto;
import com.wonday.farm.member.identity.NationalityType;
import com.wonday.farm.member.identity.StoredIdentity;
import com.wonday.farm.salary.dto.SalaryAccountRequest;
import com.wonday.farm.salary.dto.SalaryAccountResponse;
import com.wonday.farm.salary.service.SalaryAccountService;
import com.wonday.farm.testsupport.MySqlTestDatabase;

/* kwp6zgnrsh */
@Tag("integration")
@SpringBootTest(properties = "farm.wonbank.enabled=false")
@Import(MySqlTestDatabase.class)
@DisplayName("농업 급여 계좌 원뱅킹 동의 연결 MySQL 통합 테스트")
class WonbankAccountLinkIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 3, 0);

	private static final String ACCOUNT_REF = "11111111-1111-4111-8111-111111111111";

	private static final String CUSTOMER_REF = "22222222-2222-4222-8222-222222222222";

	private static final String ACCOUNT_NUMBER = "1002123456789";
	private static final String HOLDER = "계좌 연결 테스트 회원";

	@Autowired
	private WonbankAccountLinkService registrations;

	@Autowired
	private WonbankAccountLinkPreparationService preparations;

	@Autowired
	private WonbankAccountLinkStore store;

	@Autowired
	private SalaryAccountService salaryAccounts;

	@Autowired
	private WonbankOneWonStartService starts;

	@Autowired
	private WonbankOneWonConfirmService confirmations;

	@Autowired
	private MemberRepository members;

	@Autowired
	private IdentityCrypto identityCrypto;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private WonbankSalaryAccountQueryService queries;

	@MockitoBean
	private WonbankOneWonClient oneWonClient;

	@MockitoBean
	private WonbankAccountGrantVerificationClient verificationClient;

	@MockitoBean(name = "farmWonbankClock")
	private Clock wonbankClock;

	@MockitoBean(name = "jobClock")
	private Clock jobClock;

	private final AtomicReference<Instant> instant = new AtomicReference<>(NOW.toInstant(ZoneOffset.UTC));

	private final List<Long> createdMemberIds = new ArrayList<>();

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("farm.identity.encryption-key", () -> key(11));
		registry.add("farm.identity.hmac-key", () -> key(12));
		registry.add("farm.wonbank.request-hmac-key", () -> key(13));
		registry.add("farm.salary-account.encryption-key", () -> key(14));
	}

	@BeforeEach
	void setUp() {
		when(wonbankClock.instant()).thenAnswer(invocation -> instant.get());
		when(jobClock.instant()).thenAnswer(invocation -> instant.get());

		when(oneWonClient.start(any(), anyString())).thenAnswer(
			invocation -> new WonbankOneWonStartResponse(UUID.randomUUID().toString(), "PENDING",
				currentUtc().atOffset(ZoneOffset.UTC), currentUtc().plusMinutes(10).atOffset(ZoneOffset.UTC)));

		when(oneWonClient.confirm(anyString(), any(), anyString())).thenAnswer(invocation -> {
			WonbankOneWonConfirmRequest request = invocation.getArgument(1);

			return new WonbankOneWonConfirmResponse(invocation.getArgument(0), "VERIFIED",
				Long.parseLong(request.externalMemberId()), ACCOUNT_REF, currentUtc().atOffset(ZoneOffset.UTC));
		});

		when(verificationClient.verify(any(), anyLong())).thenAnswer(
			invocation -> verified(invocation.getArgument(0), invocation.getArgument(1)));
	}

	@AfterEach
	void cleanUp() {
		for (Long memberId : createdMemberIds) {
			jdbc.update("delete from wonbank_account_link where member_id = ?", memberId);
			jdbc.update("delete from wonbank_one_won_verification where member_id = ?", memberId);
			jdbc.update("delete from wonbank_member_link where member_id = ?", memberId);
			jdbc.update("delete from member_salary_account where member_id = ?", memberId);
			jdbc.update("delete from member where id = ?", memberId);
		}
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("동의 미등록 상태에서도 역할에 맞는 목적과 회원 계좌 버전을 반환한다")
	void queriesUnconfiguredAccount(MemberRole role) {
		long memberId = createVerifiedMember(role);

		WonbankSalaryAccountResponse response = queries.findMine(memberId);

		assertThat(response.configured()).isFalse();
		assertThat(response.expired()).isFalse();
		assertThat(response.purpose()).isEqualTo(Purpose.forRole(role));
		assertThat(response.version()).isZero();
		assertThat(response.accountRef()).isNull();
		assertThat(response.grantRef()).isNull();
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("등록된 급여 계좌는 역할별 동의와 최신 회원 버전을 반환한다")
	void queriesConfiguredAccount(MemberRole role) {
		long memberId = createVerifiedMember(role);
		SalaryAccountRequest input = request(0L);

		registrations.register(memberId, input);

		WonbankSalaryAccountResponse response = queries.findMine(memberId);

		assertThat(response.configured()).isTrue();
		assertThat(response.expired()).isFalse();
		assertThat(response.purpose()).isEqualTo(Purpose.forRole(role));
		assertThat(response.version()).isEqualTo(1L);
		assertThat(response.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.grantRef()).isEqualTo(input.grantRef());
		assertThat(response.consentVersion()).isEqualTo("v1");
		assertThat(response.expiresAt()).isNull();
		assertThat(response.verifiedAt().getOffset())
			.isEqualTo(ZoneOffset.ofHours(9));
	}

	@Test
	@DisplayName("동의 만료 직전에는 유효하고 만료 시각과 같으면 만료로 조회한다")
	void queriesExpirationBoundary() {
		long memberId = createVerifiedMember(MemberRole.WORKER);
		SalaryAccountRequest input = request(0L);

		LocalDateTime checkedAt = currentUtc();
		LocalDateTime expiresAt = checkedAt.plusMinutes(1);

		doReturn(new WonbankAccountGrantVerificationResponse(
				memberId,
				Long.toString(memberId),
				CUSTOMER_REF,
				ACCOUNT_REF,
				input.grantRef(),
				Purpose.SALARY_RECEIVE,
				"v1",
				expiresAt.atOffset(ZoneOffset.UTC),
				checkedAt.atOffset(ZoneOffset.UTC)
			))
			.when(verificationClient).verify(any(), anyLong());

		registrations.register(memberId, input);

		Map<String, Object> before = accountLink(memberId);

		at(expiresAt.minusNanos(1_000));

		WonbankSalaryAccountResponse justBefore = queries.findMine(memberId);

		assertThat(justBefore.configured()).isTrue();
		assertThat(justBefore.expired()).isFalse();

		at(expiresAt);

		WonbankSalaryAccountResponse expired = queries.findMine(memberId);

		assertThat(expired.configured()).isTrue();
		assertThat(expired.expired()).isTrue();
		assertThat(expired.version()).isEqualTo(1L);

		// 조회는 저장된 설정이나 버전을 변경하지 않는다.
		assertThat(accountLink(memberId)).isEqualTo(before);
		assertThat(memberVersion(memberId)).isEqualTo(1L);
	}

	@Test
	@DisplayName("계좌 해제 후에는 과거 참조값을 반환하지 않고 증가한 버전을 유지한다")
	void queriesUnlinkedAccount() {
		long memberId = createVerifiedMember(MemberRole.WORKER);

		registrations.register(memberId, request(0L));
		salaryAccounts.remove(memberId, 1L);

		WonbankSalaryAccountResponse response = queries.findMine(memberId);

		assertThat(response.configured()).isFalse();
		assertThat(response.expired()).isFalse();
		assertThat(response.version()).isEqualTo(2L);
		assertThat(response.accountRef()).isNull();
		assertThat(response.grantRef()).isNull();
		assertThat(response.consentVersion()).isNull();

		assertThat(accountLink(memberId).get("unlinked_at")).isNotNull();
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("역할에 맞는 동의와 표시용 계좌 및 회원 버전을 함께 저장한다")
	void registersAccountAndGrantTogether(MemberRole role) {
		long memberId = createVerifiedMember(role);
		SalaryAccountRequest request = request(0L);

		SalaryAccountResponse response = registrations.register(memberId, request);

		assertThat(response.registered()).isTrue();
		assertThat(response.bankCode()).isEqualTo("020");
		assertThat(response.maskedAccountNumber()).isEqualTo("*********6789");
		assertThat(response.accountHolderName()).isEqualTo(HOLDER);
		assertThat(response.version()).isEqualTo(1L);

		Map<String, Object> link = accountLink(memberId);

		assertThat(link.get("purpose")).isEqualTo(Purpose.forRole(role).name());
		assertThat(link.get("account_ref")).isEqualTo(ACCOUNT_REF);
		assertThat(link.get("grant_ref")).isEqualTo(request.grantRef());
		assertThat(link.get("unlinked_at")).isNull();

		assertThat(legacyAccountCount(memberId)).isEqualTo(1L);
		assertThat(memberVersion(memberId)).isEqualTo(1L);

		verify(verificationClient).verify(
			new WonbankAccountGrantVerificationRequest(Long.toString(memberId), ACCOUNT_REF, request.grantRef(),
				Purpose.forRole(role)), memberId);
	}

	@Test
	@DisplayName("검증 중 계좌를 삭제하면 늦은 검증 결과가 계좌를 복구하지 못한다")
	void rejectsResultAfterRemoval() {
		long memberId = createVerifiedMember(MemberRole.WORKER);

		registrations.register(memberId, request(0L));

		WonbankAccountLinkPreparation plan = preparations.prepare(memberId, request(1L));

		WonbankAccountGrantVerificationResponse response = verified(plan.request(), plan.wonbankLinkId());

		salaryAccounts.remove(memberId, 1L);

		Map<String, Object> afterRemoval = accountLink(memberId);

		assertConflict(() -> store.save(plan, response));

		assertThat(legacyAccountCount(memberId)).isZero();
		assertThat(accountLink(memberId)).isEqualTo(afterRemoval);
		assertThat(afterRemoval.get("unlinked_at")).isNotNull();
		assertThat(memberVersion(memberId)).isEqualTo(2L);
	}

	@Test
	@DisplayName("검증 중 일반 계좌 변경이 발생하면 이전 결과가 새 계좌를 덮어쓰지 못한다")
	void rejectsResultAfterLegacyReplacement() {
		long memberId = createVerifiedMember(MemberRole.EMPLOYER);

		registrations.register(memberId, request(0L));

		WonbankAccountLinkPreparation plan = preparations.prepare(memberId, request(1L));

		WonbankAccountGrantVerificationResponse response = verified(plan.request(), plan.wonbankLinkId());

		salaryAccounts.replace(memberId, new SalaryAccountRequest("020", "1002987654321", HOLDER, 1L));

		Map<String, Object> afterReplacement = accountLink(memberId);

		assertConflict(() -> store.save(plan, response));

		assertThat(accountLink(memberId)).isEqualTo(afterReplacement);
		assertThat(afterReplacement.get("unlinked_at")).isNotNull();

		SalaryAccountResponse current = salaryAccounts.findMine(memberId);

		assertThat(current.maskedAccountNumber()).isEqualTo("*********4321");
		assertThat(current.version()).isEqualTo(2L);
	}

	@Test
	@DisplayName("검증 중 1원 재인증으로 회원 연결 버전이 바뀌면 이전 결과를 거절한다")
	void rejectsResultAfterReverification() {
		long memberId = createVerifiedMember(MemberRole.WORKER);

		WonbankAccountLinkPreparation plan = preparations.prepare(memberId, request(0L));

		WonbankAccountGrantVerificationResponse response = verified(plan.request(), plan.wonbankLinkId());

		at(NOW.plusMinutes(3));
		verifyMember(memberId);

		assertConflict(() -> store.save(plan, response));

		assertThat(legacyAccountCount(memberId)).isZero();
		assertThat(accountLinkCount(memberId)).isZero();
		assertThat(memberVersion(memberId)).isZero();
	}

	@Test
	@DisplayName("표시용 계좌 INSERT 실패 시 동의 설정과 회원 버전도 롤백한다")
	void rollsBackAllChangesWhenAccountInsertFails() throws SQLException {
		long memberId = createVerifiedMember(MemberRole.WORKER);
		SalaryAccountRequest request = request(0L);

		String triggerName = "tr_salary_insert_" + UUID.randomUUID().toString().replace("-", "");

		try (Connection connection = MySqlTestDatabase.rootConnection(
			"farm_db"); Statement ddl = connection.createStatement()) {
			ddl.execute("""
				CREATE TRIGGER %s
				BEFORE INSERT ON member_salary_account
				FOR EACH ROW
				BEGIN
				    IF NEW.member_id = %d THEN
				        SIGNAL SQLSTATE '45000'
				            SET MESSAGE_TEXT = 'test salary account insert failure';
				    END IF;
				END
				""".formatted(triggerName, memberId));

			try {
				assertThatThrownBy(() -> registrations.register(memberId, request)).hasRootCauseInstanceOf(
					SQLException.class);

				assertThat(legacyAccountCount(memberId)).isZero();
				assertThat(accountLinkCount(memberId)).isZero();
				assertThat(memberVersion(memberId)).isZero();
			} finally {
				ddl.execute("DROP TRIGGER IF EXISTS " + triggerName);
			}
		}

		// DB 오류를 제거하면 같은 버전으로 다시 등록할 수 있다.
		SalaryAccountResponse recovered = registrations.register(memberId, request);

		assertThat(recovered.version()).isEqualTo(1L);
		assertThat(legacyAccountCount(memberId)).isEqualTo(1L);
		assertThat(accountLinkCount(memberId)).isEqualTo(1L);
	}

	@Test
	@DisplayName("입력 계좌번호가 1원 인증 계좌와 다르면 원뱅킹 동의 검증 전에 거절한다")
	void rejectsDifferentAccountNumberBeforeRemoteCall() {
		long memberId = createVerifiedMember(MemberRole.WORKER);

		SalaryAccountRequest request = new SalaryAccountRequest("020", "1002987654321", HOLDER, 0L, ACCOUNT_REF,
			UUID.randomUUID().toString());

		assertConflict(() -> registrations.register(memberId, request));

		assertThat(legacyAccountCount(memberId)).isZero();
		assertThat(accountLinkCount(memberId)).isZero();

		verify(verificationClient, never()).verify(any(), anyLong());
	}

	private long createVerifiedMember(MemberRole role) {
		Member member = members.saveAndFlush(
			new Member("account-link-" + UUID.randomUUID(), "unused-test-password", HOLDER, "01012345678", role));

		long memberId = member.getId().longValue();
		createdMemberIds.add(memberId);

		String syntheticNumber = String.format(Locale.ROOT, "%013d",
			Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 10_000_000_000_000L));

		StoredIdentity identity = identityCrypto.protect(memberId, NationalityType.DOMESTIC, syntheticNumber);

		jdbc.update("""
				update member
				set nationality_type = ?,
				    identity_type = ?,
				    identity_ciphertext = ?,
				    identity_hmac = ?
				where id = ?
				""", identity.nationalityType().name(), identity.identityType().name(), identity.ciphertext(),
			identity.hmac(), memberId);

		at(NOW);
		verifyMember(memberId);
		at(NOW.plusMinutes(2));

		return memberId;
	}

	private void verifyMember(long memberId) {
		String requestRef = UUID.randomUUID().toString();

		starts.start(memberId, requestRef, "020", ACCOUNT_NUMBER);

		confirmations.confirm(memberId, requestRef, UUID.randomUUID().toString(), "001234");
	}

	private SalaryAccountRequest request(long version) {
		return new SalaryAccountRequest("020", ACCOUNT_NUMBER, HOLDER, version, ACCOUNT_REF,
			UUID.randomUUID().toString());
	}

	private WonbankAccountGrantVerificationResponse verified(WonbankAccountGrantVerificationRequest request,
		long linkId) {
		return new WonbankAccountGrantVerificationResponse(linkId, request.externalMemberId(), CUSTOMER_REF,
			request.accountRef(), request.grantRef(), request.scope(), "v1", null,
			currentUtc().atOffset(ZoneOffset.UTC));
	}

	private Map<String, Object> accountLink(long memberId) {
		return jdbc.queryForMap("""
			select *
			from wonbank_account_link
			where member_id = ?
			""", memberId);
	}

	private long legacyAccountCount(long memberId) {
		return jdbc.queryForObject("""
			select count(*)
			from member_salary_account
			where member_id = ?
			""", Long.class, memberId).longValue();
	}

	private long accountLinkCount(long memberId) {
		return jdbc.queryForObject("""
			select count(*)
			from wonbank_account_link
			where member_id = ?
			""", Long.class, memberId).longValue();
	}

	private long memberVersion(long memberId) {
		return jdbc.queryForObject("""
			select salary_account_version
			from member
			where id = ?
			""", Long.class, memberId).longValue();
	}

	private void assertConflict(Runnable action) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(WonbankAccountLinkException.class,
			exception -> assertThat(exception.getStatus()).isEqualTo(HttpStatus.CONFLICT));
	}

	private void at(LocalDateTime value) {
		instant.set(value.toInstant(ZoneOffset.UTC));
	}

	private LocalDateTime currentUtc() {
		return LocalDateTime.ofInstant(instant.get(), ZoneOffset.UTC);
	}

	private static String key(int value) {
		byte[] bytes = new byte[32];
		Arrays.fill(bytes, (byte)value);

		return Base64.getEncoder().encodeToString(bytes);
	}
}
