package com.wonday.farm.banking.onewon.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import java.sql.SQLException;

import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonRecoveryResponse;
import com.wonday.farm.banking.service.WonbankConnectionQueryService;
import com.wonday.farm.banking.onewon.exception.WonbankOneWonException;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.onewon.client.WonbankOneWonClient;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.service.WonbankOneWonStartStore.Plan;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.member.identity.IdentityCrypto;
import com.wonday.farm.member.identity.NationalityType;
import com.wonday.farm.member.identity.StoredIdentity;
import com.wonday.farm.testsupport.MySqlTestDatabase;

/* kwp6zgnrsh */
@Tag("integration")
@SpringBootTest(properties = "farm.wonbank.enabled=false")
@Import(MySqlTestDatabase.class)
@DisplayName("농업 원뱅킹 1원 인증 시작 MySQL 통합 테스트")
class WonbankOneWonStartIntegrationTest {

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 3, 0);

	private static final String BANK_CODE = "020";
	private static final String ACCOUNT_NUMBER = "1002123456789";

	@Autowired
	private WonbankOneWonStartService service;

	@Autowired
	private WonbankOneWonStartStore store;

	@Autowired
	private MemberRepository members;

	@Autowired
	private IdentityCrypto identityCrypto;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private WonbankOneWonConfirmService confirmations;

	@Autowired
	private WonbankOneWonConfirmStore confirmationStore;

	@Autowired
	private WonbankConnectionQueryService queries;

	@MockitoBean
	private WonbankOneWonClient client;

	@MockitoBean(name = "farmWonbankClock")
	private Clock clock;

	private final List<Long> createdMemberIds = new ArrayList<>();

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("farm.identity.encryption-key", () -> key(11));
		registry.add("farm.identity.hmac-key", () -> key(12));
		registry.add("farm.wonbank.request-hmac-key", () -> key(13));
	}

	@BeforeEach
	void setUp() {
		when(clock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC));
	}

	@AfterEach
	void cleanUp() {
		// 공유 테스트 DB 전체를 지우지 않고 이 테스트의 회원 데이터만 정리한다.
		for (Long memberId : createdMemberIds) {
			jdbc.update("""
				delete from wonbank_one_won_verification
				where member_id = ?
				""", memberId);

			jdbc.update("""
				delete from wonbank_member_link
				where member_id = ?
				""", memberId);

			jdbc.update("""
				delete from member
				where id = ?
				""", memberId);
		}
	}

	@Test
	@DisplayName("V24와 V25가 적용되어 인증 테이블과 암호화 요청 컬럼을 생성한다")
	void appliesVerificationMigrations() {
		assertThat(jdbc.queryForObject("""
			select count(*)
			from flyway_schema_history
			where version in ('24', '25')
			  and success = true
			""", Long.class)).isEqualTo(2L);

		assertThat(jdbc.queryForObject("""
			select count(*)
			from information_schema.columns
			where table_schema = database()
			  and table_name = 'wonbank_one_won_verification'
			  and column_name = 'start_request_ciphertext'
			""", Long.class)).isEqualTo(1L);
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("고용주와 근로자는 인증 시작 결과를 저장하고 같은 요청에 재입금하지 않는다")
	void startsOnceAndReturnsCachedResult(MemberRole role) {
		long memberId = createMember(role);
		String requestRef = UUID.randomUUID().toString();
		WonbankOneWonStartResponse response = response();

		when(client.start(any(), anyString())).thenReturn(response);

		assertSameStartResult(start(memberId, requestRef), response);
		Map<String, Object> before = verification(memberId, requestRef);

		assertThat(before.get("status")).isEqualTo("PENDING");
		assertThat(before.get("verification_ref")).isEqualTo(response.verificationRef());

		assertThat(before.get("start_request_ciphertext").toString()).startsWith("v1:");

		assertThat(before.get("start_request_hmac").toString()).matches("[0-9a-f]{64}");

		assertSameStartResult(start(memberId, requestRef), response);
		assertThat(verification(memberId, requestRef)).isEqualTo(before);

		verify(client, times(1)).start(any(), eq("one-won-start:" + requestRef));
	}

	@Test
	@DisplayName("응답 불명 후 회원 정보가 바뀌어도 최초 요청과 키로 복구한다")
	void retriesFrozenRequestAfterProfileChange() {
		long memberId = createMember(MemberRole.WORKER);
		String requestRef = UUID.randomUUID().toString();

		WonbankCommunicationException timeout = new WonbankCommunicationException(
			WonbankCommunicationException.Reason.TIMEOUT);

		WonbankOneWonStartResponse response = response();

		when(client.start(any(), anyString())).thenThrow(timeout).thenReturn(response);

		assertThatThrownBy(() -> start(memberId, requestRef)).isSameAs(timeout);

		assertThat(verification(memberId, requestRef).get("status")).isEqualTo("STARTING");

		jdbc.update("""
			update member
			set name = '변경된 이름',
			    phone = '01099998888'
			where id = ?
			""", memberId);

		assertSameStartResult(start(memberId, requestRef), response);
		ArgumentCaptor<WonbankOneWonStartRequest> requestCaptor = ArgumentCaptor.forClass(
			WonbankOneWonStartRequest.class);

		verify(client, times(2)).start(requestCaptor.capture(), eq("one-won-start:" + requestRef));

		List<WonbankOneWonStartRequest> requests = requestCaptor.getAllValues();

		assertThat(requests).hasSize(2);
		assertThat(requests.get(1)).isEqualTo(requests.get(0));

		assertThat(requests.get(1).name()).isEqualTo("연동 테스트 회원");
		assertThat(requests.get(1).phone()).isEqualTo("01012345678");

		assertThat(verification(memberId, requestRef).get("status")).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("인증 완료와 회원 연결을 함께 저장하고 재요청은 저장된 결과를 반환한다")
	void confirmsAndLinksMemberOnce() {
		long memberId = createMember(MemberRole.WORKER);
		String requestRef = UUID.randomUUID().toString();
		String confirmationRef = UUID.randomUUID().toString();

		WonbankOneWonStartResponse started = preparePendingVerification(memberId, requestRef);

		WonbankOneWonConfirmResponse remote = confirmedResponse(memberId, started.verificationRef());

		when(client.confirm(anyString(), any(), anyString())).thenReturn(remote);

		WonbankOneWonConfirmResponse result = confirmations.confirm(memberId, requestRef, confirmationRef, "001234");

		assertThat(result.verificationRef()).isEqualTo(remote.verificationRef());
		assertThat(result.linkId()).isEqualTo(remote.linkId());
		assertThat(result.accountRef()).isEqualTo(remote.accountRef());
		assertThat(result.verifiedAt().toInstant()).isEqualTo(remote.verifiedAt().toInstant());
		assertThat(result.verifiedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		Map<String, Object> verificationBefore = verification(memberId, requestRef);
		Map<String, Object> linkBefore = memberLink(memberId);

		assertThat(verificationBefore.get("status")).isEqualTo("VERIFIED");
		assertThat(((Number)linkBefore.get("wonbank_link_id")).longValue()).isEqualTo(remote.linkId());
		assertThat(linkBefore.get("verified_account_ref")).isEqualTo(remote.accountRef());

		confirmations.confirm(memberId, requestRef, confirmationRef, "001234");

		// 已完成的认证不受迟到的错误影响。
		confirmationStore.recordTerminalFailure(memberId, requestRef, WonbankOneWonException.Reason.LOCKED);

		assertThat(verification(memberId, requestRef)).isEqualTo(verificationBefore);
		assertThat(memberLink(memberId)).isEqualTo(linkBefore);

		verify(client, times(1)).confirm(eq(started.verificationRef()), any(),
			eq("one-won-confirm:" + requestRef + ":" + confirmationRef));
	}

	@Test
	@DisplayName("인증 UPDATE 실패 시 삽입된 회원 연결도 롤백하고 같은 확인 키로 복구한다")
	void rollsBackMemberLinkWhenVerificationUpdateFails() throws SQLException {
		long memberId = createMember(MemberRole.EMPLOYER);
		String requestRef = UUID.randomUUID().toString();
		String confirmationRef = UUID.randomUUID().toString();

		WonbankOneWonStartResponse started = preparePendingVerification(memberId, requestRef);

		when(client.confirm(anyString(), any(), anyString())).thenReturn(
			confirmedResponse(memberId, started.verificationRef()));

		Map<String, Object> before = verification(memberId, requestRef);
		long verificationId = ((Number)before.get("id")).longValue();

		String triggerName = "tr_wb_confirm_" + UUID.randomUUID().toString().replace("-", "");

		// 격리된 테스트 컨테이너에서 트리거 생성·삭제에만 root를 사용한다.
		try (Connection connection = MySqlTestDatabase.rootConnection(
			"farm_db"); Statement ddl = connection.createStatement()) {
			ddl.execute("""
				CREATE TRIGGER %s
				BEFORE UPDATE ON wonbank_one_won_verification
				FOR EACH ROW
				BEGIN
				    IF NEW.id = %d AND NEW.status = 'VERIFIED' THEN
				        SIGNAL SQLSTATE '45000'
				            SET MESSAGE_TEXT = 'test verification update failure';
				    END IF;
				END
				""".formatted(triggerName, verificationId));

			try {
				assertThatThrownBy(() -> confirmations.confirm(memberId, requestRef, confirmationRef,
					"001234")).hasRootCauseInstanceOf(SQLException.class);

				assertThat(verification(memberId, requestRef)).isEqualTo(before);

				assertThat(memberLinkCount(memberId)).isZero();
			} finally {
				ddl.execute("DROP TRIGGER IF EXISTS " + triggerName);
			}
		}

		// 같은 확인 키로 원뱅킹의 성공 결과를 다시 받아 저장한다.
		confirmations.confirm(memberId, requestRef, confirmationRef, "001234");

		assertThat(verification(memberId, requestRef).get("status")).isEqualTo("VERIFIED");

		assertThat(memberLinkCount(memberId)).isEqualTo(1L);

		verify(client, times(2)).confirm(eq(started.verificationRef()), any(),
			eq("one-won-confirm:" + requestRef + ":" + confirmationRef));
	}

	@Test
	@DisplayName("다른 회원은 인증 요청 UUID를 알아도 인증번호 확인을 진행할 수 없다")
	void rejectsOtherMemberConfirmation() {
		long ownerId = createMember(MemberRole.WORKER);
		long otherId = createMember(MemberRole.EMPLOYER);
		String requestRef = UUID.randomUUID().toString();

		preparePendingVerification(ownerId, requestRef);

		assertThatThrownBy(() -> confirmations.confirm(otherId, requestRef, UUID.randomUUID().toString(),
			"001234")).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(404));

		assertThat(verification(ownerId, requestRef).get("status")).isEqualTo("PENDING");
		assertThat(memberLinkCount(ownerId)).isZero();
		assertThat(memberLinkCount(otherId)).isZero();

		verify(client, never()).confirm(anyString(), any(), anyString());
	}

	private WonbankOneWonStartResponse preparePendingVerification(long memberId, String requestRef) {
		WonbankOneWonStartResponse started = response();

		when(client.start(any(), anyString())).thenReturn(started);

		start(memberId, requestRef);

		when(clock.instant()).thenReturn(NOW.plusMinutes(1).toInstant(ZoneOffset.UTC));

		return started;
	}

	private WonbankOneWonConfirmResponse confirmedResponse(long memberId, String verificationRef) {
		return new WonbankOneWonConfirmResponse(verificationRef, "VERIFIED", memberId, UUID.randomUUID().toString(),
			NOW.plusSeconds(30).atOffset(ZoneOffset.UTC));
	}

	private Map<String, Object> memberLink(long memberId) {
		return jdbc.queryForMap("""
			select *
			from wonbank_member_link
			where member_id = ?
			""", memberId);
	}

	private long memberLinkCount(long memberId) {
		return jdbc.queryForObject("""
			select count(*)
			from wonbank_member_link
			where member_id = ?
			""", Long.class, memberId).longValue();
	}

	@Test
	@DisplayName("같은 요청 참조값으로 계좌번호를 변경하면 추가 호출 없이 거절한다")
	void rejectsChangedAccountForSameRequest() {
		long memberId = createMember(MemberRole.WORKER);
		String requestRef = UUID.randomUUID().toString();

		when(client.start(any(), anyString())).thenReturn(response());

		start(memberId, requestRef);

		Map<String, Object> before = verification(memberId, requestRef);

		assertThatThrownBy(
			() -> service.start(memberId, requestRef, BANK_CODE, "1002987654321")).isInstanceOfSatisfying(
			ResponseStatusException.class, exception -> assertThat(exception.getStatusCode().value()).isEqualTo(409));

		assertThat(verification(memberId, requestRef)).isEqualTo(before);

		verify(client, times(1)).start(any(), anyString());
	}

	@Test
	@DisplayName("진행 중인 인증이 있으면 다른 요청으로 추가 인증을 시작하지 않는다")
	void rejectsAnotherActiveRequest() {
		long memberId = createMember(MemberRole.EMPLOYER);

		store.prepare(memberId, UUID.randomUUID().toString(), BANK_CODE, ACCOUNT_NUMBER);

		assertThatThrownBy(() -> store.prepare(memberId, UUID.randomUUID().toString(), BANK_CODE,
			ACCOUNT_NUMBER)).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(409));

		assertThat(verificationCount(memberId)).isEqualTo(1L);

		verifyNoInteractions(client);
	}

	@Test
	@DisplayName("MySQL도 같은 회원의 진행 중 인증 두 건을 거절한다")
	void databaseRejectsDuplicateActiveVerification() {
		long memberId = createMember(MemberRole.WORKER);

		store.prepare(memberId, UUID.randomUUID().toString(), BANK_CODE, ACCOUNT_NUMBER);

		assertThatThrownBy(() -> jdbc.update("""
				insert into wonbank_one_won_verification (
				    member_id,
				    request_ref,
				    start_request_key,
				    start_request_hmac,
				    status,
				    created_at,
				    updated_at,
				    version
				) values (?, ?, ?, ?, 'STARTING', ?, ?, 0)
				""", memberId, UUID.randomUUID().toString(), UUID.randomUUID().toString(), "a".repeat(64), NOW,
			NOW)).isInstanceOf(DataIntegrityViolationException.class)
			.hasMessageContaining("uq_wonbank_verification_active_member");

		assertThat(verificationCount(memberId)).isEqualTo(1L);
	}

	@Test
	@DisplayName("원뱅킹 시작 응답을 반복 저장해도 기존 결과와 버전은 유지한다")
	void keepsStoredResponseOnReplay() {
		long memberId = createMember(MemberRole.WORKER);
		String requestRef = UUID.randomUUID().toString();

		Plan plan = store.prepare(memberId, requestRef, BANK_CODE, ACCOUNT_NUMBER);

		WonbankOneWonStartResponse response = response();

		store.recordStarted(memberId, plan.requestRef(), response);

		Map<String, Object> before = verification(memberId, requestRef);

		store.recordStarted(memberId, plan.requestRef(), response);

		assertThat(verification(memberId, requestRef)).isEqualTo(before);
	}

	@Test
	@DisplayName("인증 확인 없이 만료 시각이 되면 원뱅킹에서 종료를 확인하고 새 요청을 시작한다")
	void startsAgainAfterExpiryWithoutConfirming() {
		long memberId = createMember(MemberRole.WORKER);
		String oldRequest = UUID.randomUUID().toString();
		WonbankOneWonStartResponse original = response();
		WonbankOneWonStartResponse next = new WonbankOneWonStartResponse(UUID.randomUUID().toString(), "PENDING",
			NOW.plusMinutes(10).atOffset(ZoneOffset.UTC), NOW.plusMinutes(20).atOffset(ZoneOffset.UTC));
		when(client.start(any(), anyString())).thenReturn(original, next);
		start(memberId, oldRequest);
		when(clock.instant()).thenReturn(NOW.plusMinutes(10).toInstant(ZoneOffset.UTC));
		when(client.recover(original.verificationRef(), memberId)).thenReturn(new WonbankOneWonRecoveryResponse(
			original.verificationRef(), WonbankOneWonRecoveryResponse.Status.EXPIRED, original.expiresAt(), null));

		String newRequest = UUID.randomUUID().toString();
		assertSameStartResult(start(memberId, newRequest), next);
		assertThat(verification(memberId, oldRequest).get("status")).isEqualTo("EXPIRED");
		assertThat(verification(memberId, newRequest).get("status")).isEqualTo("PENDING");
		assertThat(queries.findCurrentVerification(memberId).requestRef()).isEqualTo(newRequest);
		verify(client, never()).confirm(anyString(), any(), anyString());
		verify(client, times(2)).start(any(), anyString());
	}

	@Test
	@DisplayName("만료 직전에는 새 인증을 막고 만료 시각부터 현재 조회와 DB의 진행 상태를 함께 정리한다")
	void currentQueryReconcilesExpiryAtBoundary() {
		long memberId = createMember(MemberRole.EMPLOYER);
		String request = UUID.randomUUID().toString();
		WonbankOneWonStartResponse original = response();
		when(client.start(any(), anyString())).thenReturn(original);
		start(memberId, request);
		when(clock.instant()).thenReturn(NOW.plusMinutes(10).minusNanos(1000).toInstant(ZoneOffset.UTC));
		assertThat(queries.findCurrentVerification(memberId).exists()).isTrue();
		assertThatThrownBy(() -> start(memberId, UUID.randomUUID().toString()))
			.isInstanceOf(ResponseStatusException.class);
		verify(client, never()).recover(anyString(), anyLong());

		when(clock.instant()).thenReturn(NOW.plusMinutes(10).toInstant(ZoneOffset.UTC));
		when(client.recover(original.verificationRef(), memberId)).thenReturn(new WonbankOneWonRecoveryResponse(
			original.verificationRef(), WonbankOneWonRecoveryResponse.Status.EXPIRED, original.expiresAt(), null));
		assertThat(queries.findCurrentVerification(memberId).exists()).isFalse();
		assertThat(verification(memberId, request).get("status")).isEqualTo("EXPIRED");
		assertThatThrownBy(() -> start(memberId, request)).isInstanceOf(ResponseStatusException.class);
		verify(client, times(1)).start(any(), anyString());
	}

	@org.junit.jupiter.params.ParameterizedTest
	@org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
	@DisplayName("은행 인증 성공 응답만 유실됐다면 만료 후 조회·재시작에서 성공과 회원 연결을 복구한다")
	void recoversLostConfirmationBeforeExpiring(boolean throughStart) {
		long memberId = createMember(MemberRole.WORKER);
		String request = UUID.randomUUID().toString();
		WonbankOneWonStartResponse original = response();
		when(client.start(any(), anyString())).thenReturn(original);
		start(memberId, request);
		when(client.confirm(anyString(), any(), anyString())).thenThrow(
			new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT));
		assertThatThrownBy(() -> confirmations.confirm(memberId, request, UUID.randomUUID().toString(), "123456"))
			.isInstanceOf(WonbankCommunicationException.class);
		when(clock.instant()).thenReturn(NOW.plusMinutes(10).toInstant(ZoneOffset.UTC));
		WonbankOneWonConfirmResponse confirmation = new WonbankOneWonConfirmResponse(original.verificationRef(),
			"VERIFIED", 700L, "11111111-1111-4111-8111-111111111111", NOW.plusMinutes(1).atOffset(ZoneOffset.UTC));
		when(client.recover(original.verificationRef(), memberId)).thenReturn(new WonbankOneWonRecoveryResponse(
			original.verificationRef(), WonbankOneWonRecoveryResponse.Status.VERIFIED, original.expiresAt(), confirmation));

		if (throughStart) {
			assertThatThrownBy(() -> start(memberId, UUID.randomUUID().toString()))
				.isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode().value()).isEqualTo(409));
		} else {
			assertThat(queries.findCurrentVerification(memberId).exists()).isFalse();
		}
		assertThat(verification(memberId, request).get("status")).isEqualTo("VERIFIED");
		assertThat(queries.findMemberLink(memberId).linked()).isTrue();
		assertThat(queries.findMemberLink(memberId).linkId()).isEqualTo(700L);
		Map<String, Object> saved = verification(memberId, request);
		assertThat(queries.findCurrentVerification(memberId).exists()).isFalse();
		assertThat(verification(memberId, request)).isEqualTo(saved);
		verify(client, times(1)).start(any(), anyString());
	}

	@Test
	@DisplayName("복구 응답이 불명확하면 임의로 만료시키거나 새 1원을 입금하지 않는다")
	void preservesExpiredPendingWhenRecoveryFails() {
		long memberId = createMember(MemberRole.WORKER);
		String request = UUID.randomUUID().toString();
		when(client.start(any(), anyString())).thenReturn(response());
		start(memberId, request);
		Map<String, Object> before = verification(memberId, request);
		when(clock.instant()).thenReturn(NOW.plusMinutes(10).toInstant(ZoneOffset.UTC));
		when(client.recover(anyString(), eq(memberId))).thenThrow(
			new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT));
		assertThatThrownBy(() -> start(memberId, UUID.randomUUID().toString())).isInstanceOf(WonbankCommunicationException.class);
		assertThatThrownBy(() -> queries.findCurrentVerification(memberId)).isInstanceOf(WonbankCommunicationException.class);
		assertThat(verification(memberId, request)).isEqualTo(before);
		verify(client, times(1)).start(any(), anyString());
	}

	private WonbankOneWonStartResponse start(long memberId, String requestRef) {
		return service.start(memberId, requestRef, BANK_CODE, ACCOUNT_NUMBER);
	}

	private long createMember(MemberRole role) {
		Member member = members.saveAndFlush(
			new Member("bank-test-" + UUID.randomUUID(), "unused-test-password-hash", "연동 테스트 회원", "01012345678",
				role));

		long memberId = member.getId().longValue();
		createdMemberIds.add(memberId);

		// 실제 식별번호가 아닌 13자리 합성 데이터다.
		String identityNumber = String.format(Locale.ROOT, "%013d",
			Math.floorMod(UUID.randomUUID().getMostSignificantBits(), 10_000_000_000_000L));

		StoredIdentity identity = identityCrypto.protect(memberId, NationalityType.DOMESTIC, identityNumber);

		jdbc.update("""
				update member
				set nationality_type = ?,
				    identity_type = ?,
				    identity_ciphertext = ?,
				    identity_hmac = ?
				where id = ?
				""", identity.nationalityType().name(), identity.identityType().name(), identity.ciphertext(),
			identity.hmac(), memberId);

		return memberId;
	}

	private Map<String, Object> verification(long memberId, String requestRef) {
		return jdbc.queryForMap("""
			select *
			from wonbank_one_won_verification
			where member_id = ?
			  and request_ref = ?
			""", memberId, requestRef);
	}

	private long verificationCount(long memberId) {
		return jdbc.queryForObject("""
			select count(*)
			from wonbank_one_won_verification
			where member_id = ?
			""", Long.class, memberId).longValue();
	}

	private WonbankOneWonStartResponse response() {
		return new WonbankOneWonStartResponse(UUID.randomUUID().toString(), "PENDING", NOW.atOffset(ZoneOffset.UTC),
			NOW.plusMinutes(10).atOffset(ZoneOffset.UTC));
	}

	private static String key(int value) {
		byte[] bytes = new byte[32];
		Arrays.fill(bytes, (byte)value);

		return Base64.getEncoder().encodeToString(bytes);
	}

	private void assertSameStartResult(WonbankOneWonStartResponse actual, WonbankOneWonStartResponse expected) {
		assertThat(actual.verificationRef()).isEqualTo(expected.verificationRef());

		assertThat(actual.status()).isEqualTo(expected.status());

		assertThat(actual.createdAt().toInstant()).isEqualTo(expected.createdAt().toInstant());

		assertThat(actual.expiresAt().toInstant()).isEqualTo(expected.expiresAt().toInstant());

		assertThat(actual.createdAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(actual.expiresAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
	}
}