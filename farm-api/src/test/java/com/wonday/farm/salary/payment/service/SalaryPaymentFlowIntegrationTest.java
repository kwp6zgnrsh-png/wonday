package com.wonday.farm.salary.payment.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.wonday.farm.salary.payment.entity.SalaryPayment.Status;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

import com.wonday.farm.banking.callback.dto.WonbankTransactionSucceededEvent;
import com.wonday.farm.banking.callback.serialization.WonbankCallbackJson;
import com.wonday.farm.banking.callback.service.WonbankCallbackInboxProcessor;
import com.wonday.farm.banking.callback.service.WonbankCallbackReceiveService;
import com.wonday.farm.work.service.WorkCompletionService;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.exception.WonbankCommunicationException;
import com.wonday.farm.banking.salary.client.WonbankSalaryPaymentClient;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentRequest;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResolution;
import com.wonday.farm.banking.salary.dto.WonbankSalaryPaymentResult;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException;
import com.wonday.farm.banking.salary.exception.WonbankSalaryPaymentException.Reason;
import org.mockito.ArgumentCaptor;
import com.wonday.farm.salary.payment.dto.SalaryPaymentResponse;
import com.wonday.farm.salary.payment.service.SalaryPaymentExecutionService.Outcome;
import com.wonday.farm.salary.service.SalaryAccountService;
import com.wonday.farm.testsupport.MySqlTestDatabase;
import com.wonday.farm.work.dto.WorkCompletionResponse;
import com.wonday.farm.work.service.WorkCompletionWithSalaryService;

/* kwp6zgnrsh */
@Tag("integration")
@SpringBootTest(properties = {"farm.wonbank.enabled=true", "farm.wonbank.salary-payment.background-enabled=false",
	"farm.wonbank.callback.processing-enabled=false",
	"farm.wonbank.salary-payment.retry-seconds=30", "farm.wonbank.salary-payment.lease-seconds=60"})
@Import(MySqlTestDatabase.class)
@DisplayName("근무 완료부터 급여 지급·복구까지 MySQL 통합 테스트")
class SalaryPaymentFlowIntegrationTest {

	private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");

	private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

	private static final long AMOUNT = 120_000L;

	private static final String EMPLOYER_ACCOUNT = "11111111-1111-4111-8111-111111111111";

	private static final String WORKER_ACCOUNT = "22222222-2222-4222-8222-222222222222";

	private static final String EMPLOYER_GRANT = "33333333-3333-4333-8333-333333333333";

	private static final String WORKER_GRANT = "44444444-4444-4444-8444-444444444444";

	private static final String TRANSACTION_REF = "55555555-5555-4555-8555-555555555555";

	private static final String REPLACEMENT_GRANT = "66666666-6666-4666-8666-666666666666";

	@Autowired
	private WorkCompletionWithSalaryService completions;

	@Autowired
	private SalaryPaymentExecutionService executions;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private SalaryPaymentQueryService queries;

	@Autowired
	private DataSource dataSource;

	@Autowired
	private WorkCompletionService workCompletions;

	@Autowired
	private SalaryPaymentPreparationService preparations;

	@Autowired
	private SalaryAccountService salaryAccounts;

	@Autowired
	private WonbankCallbackReceiveService callbackReceiver;

	@Autowired
	private WonbankCallbackInboxProcessor callbackProcessor;

	@Autowired
	private WonbankCallbackJson callbackJson;

	private final String callbackEventRef = UUID.randomUUID().toString();

	@MockitoBean
	private WonbankSalaryPaymentClient bank;

	@MockitoBean(name = "workCompletionClock")
	private Clock completionClock;

	@MockitoBean(name = "farmWonbankClock")
	private Clock wonbankClock;

	private final AtomicReference<Instant> currentTime = new AtomicReference<>(NOW);

	private long employerId;
	private long workerId;
	private long postingId;
	private long scheduleId;
	private long applicationId;
	private long assignmentId;

	private String failureTrigger;

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("farm.identity.encryption-key", () -> key(11));
		registry.add("farm.identity.hmac-key", () -> key(12));
		registry.add("farm.wonbank.request-hmac-key", () -> key(13));
		registry.add("farm.salary-account.encryption-key", () -> key(14));

		registry.add("farm.wonbank.service-token", () -> "salary-flow-integration-token");

		registry.add("farm.wonbank.base-url", () -> "http://127.0.0.1:1");
	}

	@BeforeEach
	void setUp() {
		when(completionClock.instant()).thenAnswer(invocation -> currentTime.get());

		when(wonbankClock.instant()).thenAnswer(invocation -> currentTime.get());

		createFixture();

		doAnswer(invocation -> {
			assertCommittedBeforeBankCall();

			WonbankSalaryPaymentRequest request = invocation.getArgument(0);

			assertThat(request.workAssignmentId()).isEqualTo(assignmentId);
			assertThat(request.employerExternalMemberId()).isEqualTo(Long.toString(employerId));
			assertThat(request.workerExternalMemberId()).isEqualTo(Long.toString(workerId));
			assertThat(request.amount()).isEqualTo(AMOUNT);

			return success();
		}).when(bank).pay(any(), anyString(), anyString());
	}

	@AfterEach
	void cleanUp() throws Exception {
		dropFailureTrigger();

		jdbc.update("delete from wonbank_callback_inbox where event_ref = ?", callbackEventRef);

		jdbc.update("delete from farm_notification where application_id = ?", applicationId);
		jdbc.update("delete from salary_payment where work_assignment_id = ?", assignmentId);
		jdbc.update("delete from work_assignment where id = ?", assignmentId);
		jdbc.update("delete from application where id = ?", applicationId);
		jdbc.update("delete from work_schedule where id = ?", scheduleId);
		jdbc.update("delete from job_posting where id = ?", postingId);
		jdbc.update("delete from wonbank_account_link where member_id in (?, ?)", employerId, workerId);
		jdbc.update("delete from wonbank_member_link where member_id in (?, ?)", employerId, workerId);
		jdbc.update("delete from member where id in (?, ?)", employerId, workerId);
	}

	@Test
	@DisplayName("급여 완료와 수신함 완료를 함께 저장하고 중복 처리해도 버전을 유지한다")
	void appliesCallbackOnce() {
		long inboxId = receiveSalaryCallback(AMOUNT);

		assertThat(callbackProcessor.process(inboxId)).isTrue();
		assertThat(paymentStatus()).isEqualTo("PAID");
		assertThat(callbackInboxStatus(inboxId)).isEqualTo("PROCESSED");

		Long salaryVersionBefore = jdbc.queryForObject("""
			select version from salary_payment
			where work_assignment_id = ?
			""", Long.class, assignmentId);

		Long inboxVersionBefore = jdbc.queryForObject("""
			select version from wonbank_callback_inbox
			where id = ?
			""", Long.class, inboxId);

		callbackReceiver.receive(callbackEventRef, callbackJson.encode(salaryCallback(AMOUNT)));

		assertThat(callbackProcessor.process(inboxId)).isTrue();

		Long salaryVersionAfter = jdbc.queryForObject("""
			select version from salary_payment
			where work_assignment_id = ?
			""", Long.class, assignmentId);

		Long inboxVersionAfter = jdbc.queryForObject("""
			select version from wonbank_callback_inbox
			where id = ?
			""", Long.class, inboxId);

		assertThat(salaryVersionAfter).isEqualTo(salaryVersionBefore);
		assertThat(inboxVersionAfter).isEqualTo(inboxVersionBefore);
		assertThat(paymentCount()).isEqualTo(1L);

		verify(bank, never()).pay(any(), anyString(), anyString());
	}

	@Test
	@DisplayName("수신함 완료 UPDATE가 실패하면 급여 PAID도 함께 롤백한다")
	void rollsBackSalaryWhenInboxCompletionFails() throws Exception {
		long inboxId = receiveSalaryCallback(AMOUNT);
		createInboxFailureTrigger(inboxId);

		assertThatThrownBy(() -> callbackProcessor.process(inboxId)).isInstanceOf(RuntimeException.class);

		assertThat(paymentStatus()).isEqualTo("CONFIRMING");
		assertThat(callbackInboxStatus(inboxId)).isEqualTo("PENDING");

		String transactionRef = jdbc.queryForObject("""
			select transaction_ref from salary_payment
			where work_assignment_id = ?
			""", String.class, assignmentId);

		assertThat(transactionRef).isNull();

		dropFailureTrigger();

		assertThat(callbackProcessor.process(inboxId)).isTrue();
		assertThat(paymentStatus()).isEqualTo("PAID");
		assertThat(callbackInboxStatus(inboxId)).isEqualTo("PROCESSED");
		assertThat(paymentCount()).isEqualTo(1L);
	}

	@Test
	@DisplayName("요청과 다른 금액의 콜백은 지급과 수신함을 완료하지 않는다")
	void rejectsCallbackWithDifferentAmount() {
		long inboxId = receiveSalaryCallback(AMOUNT + 1L);

		assertThatThrownBy(() -> callbackProcessor.process(inboxId)).isInstanceOf(IllegalArgumentException.class);

		assertThat(paymentStatus()).isEqualTo("CONFIRMING");
		assertThat(callbackInboxStatus(inboxId)).isEqualTo("PENDING");
	}

	@Test
	@DisplayName("근무 완료와 지급 요청 커밋 후 원뱅킹을 호출하고 PAID를 저장한다")
	void paysAfterCompletionAndPreparationCommit() {
		WorkCompletionResponse response = completions.complete(employerId, assignmentId);

		assertThat(response.completedAt().toInstant()).isEqualTo(NOW);
		assertThat(completedAt()).isEqualTo(NOW_UTC);
		assertThat(paymentStatus()).isEqualTo("PAID");
		assertThat(paymentCount()).isEqualTo(1L);

		assertThat(jdbc.queryForObject("""
			select transaction_ref
			from salary_payment
			where work_assignment_id = ?
			""", String.class, assignmentId)).isEqualTo(TRANSACTION_REF);

		verify(bank).pay(any(), anyString(), anyString());
	}

	@Test
	@DisplayName("실제 DB에서 고용주와 근로자는 동일한 지급 결과를 조회한다")
	void bothPartiesCanQueryPayment() {
		completions.complete(employerId, assignmentId);

		SalaryPaymentResponse employerResponse = queries.findMine(employerId, assignmentId);

		SalaryPaymentResponse workerResponse = queries.findMine(workerId, assignmentId);

		assertThat(workerResponse).isEqualTo(employerResponse);

		assertThat(employerResponse.workAssignmentId()).isEqualTo(assignmentId);
		assertThat(employerResponse.amount()).isEqualTo(AMOUNT);
		assertThat(employerResponse.status()).isEqualTo(Status.PAID);
		assertThat(employerResponse.workCompletedAt()).isEqualTo(NOW.atOffset(ZoneOffset.ofHours(9)));
		assertThat(employerResponse.paidAt()).isEqualTo(NOW.atOffset(ZoneOffset.ofHours(9)));
	}

	@Test
	@DisplayName("실제 DB의 소유자 조건으로 제3자의 지급 조회를 차단한다")
	void rejectsThirdPartyQuery() {
		completions.complete(employerId, assignmentId);

		long outsiderId = insert("""
			insert into member
				(login_id, password_hash, name, phone, role)
			values (?, ?, ?, ?, ?)
			""", "salary-outsider-" + UUID.randomUUID(), "unused-test-password", "제3자 테스트 회원", "01000000003", "WORKER");

		try {
			assertThatThrownBy(() -> queries.findMine(outsiderId, assignmentId)).isInstanceOfSatisfying(
				ResponseStatusException.class, exception -> {
					assertThat(exception.getStatusCode().value()).isEqualTo(404);
					assertThat(exception.getReason()).isEqualTo("조회 가능한 급여 지급 건이 없습니다.");
				});

			assertThatThrownBy(
				() -> queries.findMine(outsiderId, assignmentId + 1_000_000_000L)).isInstanceOfSatisfying(
				ResponseStatusException.class, exception -> {
					assertThat(exception.getStatusCode().value()).isEqualTo(404);
					assertThat(exception.getReason()).isEqualTo("조회 가능한 급여 지급 건이 없습니다.");
				});
		} finally {
			jdbc.update("delete from member where id = ?", outsiderId);
		}
	}

	@Test
	@DisplayName("지급 응답 불명 후에는 근무 완료를 유지하고 거래 조회로 복구한다")
	void recoversUnknownPaymentByQuery() {
		doThrow(new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT)).when(bank)
			.pay(any(), anyString(), anyString());

		WorkCompletionResponse response = completions.complete(employerId, assignmentId);

		assertThat(response.completedAt().toInstant()).isEqualTo(NOW);
		assertThat(completedAt()).isEqualTo(NOW_UTC);
		assertThat(paymentStatus()).isEqualTo("CONFIRMING");

		LocalDateTime nextAttemptAt = jdbc.queryForObject("""
			select next_attempt_at
			from salary_payment
			where work_assignment_id = ?
			""", (result, rowNumber) -> result.getObject("next_attempt_at", LocalDateTime.class), assignmentId);

		assertThat(nextAttemptAt).isEqualTo(NOW_UTC.plusSeconds(30));

		when(bank.find(anyLong(), anyLong(), anyString(), anyString())).thenReturn(Optional.of(success()));

		currentTime.set(NOW.plusSeconds(31));

		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.COMPLETED);

		assertThat(paymentStatus()).isEqualTo("PAID");
		assertThat(paymentCount()).isEqualTo(1L);

		// 최초 요청 외 추가 지급 요청 없이 조회로 완료한다.
		verify(bank, times(1)).pay(any(), anyString(), anyString());
		verify(bank).find(assignmentId, AMOUNT, EMPLOYER_ACCOUNT, WORKER_ACCOUNT);
	}

	@Test
	@DisplayName("PAID 저장 실패 시 완료된 근무와 기존 요청을 유지하고 조회로 복구한다")
	void recoversAfterResultUpdateFails() throws Exception {
		createFailureTrigger();

		WorkCompletionResponse response = completions.complete(employerId, assignmentId);

		assertThat(response.completedAt().toInstant()).isEqualTo(NOW);
		assertThat(completedAt()).isEqualTo(NOW_UTC);

		// 실패한 결과 저장 트랜잭션이 롤백됐다.
		assertThat(paymentStatus()).isEqualTo("CONFIRMING");

		assertThat(jdbc.queryForObject("""
			select transaction_ref
			from salary_payment
			where work_assignment_id = ?
			""", String.class, assignmentId)).isNull();

		assertThat(jdbc.queryForObject("""
			select lease_token
			from salary_payment
			where work_assignment_id = ?
			""", String.class, assignmentId)).isNotBlank();

		dropFailureTrigger();

		when(bank.find(anyLong(), anyLong(), anyString(), anyString())).thenReturn(Optional.of(success()));

		// 저장 실패로 남은 선점이 만료된 뒤 복구한다.
		currentTime.set(NOW.plusSeconds(61));

		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.COMPLETED);

		assertThat(paymentStatus()).isEqualTo("PAID");
		assertThat(paymentCount()).isEqualTo(1L);

		verify(bank, times(1)).pay(any(), anyString(), anyString());
	}

	@Test
	@DisplayName("완료 버튼을 반복 호출해도 지급 요청과 지급 행은 한 건이다")
	void repeatedCompletionDoesNotPayAgain() {
		WorkCompletionResponse first = completions.complete(employerId, assignmentId);

		WorkCompletionResponse second = completions.complete(employerId, assignmentId);

		assertThat(second).isEqualTo(first);
		assertThat(paymentStatus()).isEqualTo("PAID");
		assertThat(paymentCount()).isEqualTo(1L);

		verify(bank, times(1)).pay(any(), anyString(), anyString());
	}

	@Test
	@DisplayName("이전 동의 거절 후 시도를 정리하면 새 동의로 다음 시도에서 한 번 지급한다")
	void resumesWithReplacementGrant() {
		startRejectedPaymentAndReplaceGrant();
		when(bank.resolve(any(), anyString(), anyString())).thenReturn(retryAllowed());
		currentTime.set(NOW.plusSeconds(31));

		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.RETRY_READY);
		assertRetryReady();

		doAnswer(invocation -> {
			WonbankSalaryPaymentRequest request = invocation.getArgument(0);
			assertThat(request.attemptNumber()).isEqualTo(2L);
			assertThat(request.employerGrantRef()).isEqualTo(REPLACEMENT_GRANT);
			assertThat(request.workerGrantRef()).isEqualTo(WORKER_GRANT);
			assertThat(request.amount()).isEqualTo(AMOUNT);
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			return success();
		}).when(bank).pay(any(), anyString(), anyString());

		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.COMPLETED);
		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.SKIPPED);
		assertThat(paymentStatus()).isEqualTo("PAID");
		assertThat(paymentCount()).isEqualTo(1L);
		assertThat(completedAt()).isEqualTo(NOW_UTC);

		ArgumentCaptor<WonbankSalaryPaymentRequest> requests = ArgumentCaptor.forClass(WonbankSalaryPaymentRequest.class);
		verify(bank, times(2)).pay(requests.capture(), eq(EMPLOYER_ACCOUNT), eq(WORKER_ACCOUNT));
		assertThat(requests.getAllValues()).extracting(WonbankSalaryPaymentRequest::attemptNumber)
			.containsExactly(1L, 2L);
		assertThat(requests.getAllValues()).extracting(WonbankSalaryPaymentRequest::employerGrantRef)
			.containsExactly(EMPLOYER_GRANT, REPLACEMENT_GRANT);
		verify(bank).resolve(requests.getAllValues().get(0), EMPLOYER_ACCOUNT, WORKER_ACCOUNT);
	}

	@Test
	@DisplayName("새 동의를 연결해도 정리 응답이 기존 성공이면 다음 시도 없이 완료한다")
	void keepsExistingSuccessInsteadOfPayingWithNewGrant() {
		startRejectedPaymentAndReplaceGrant();
		when(bank.resolve(any(), anyString(), anyString())).thenReturn(new WonbankSalaryPaymentResolution(
			assignmentId, 1L, WonbankSalaryPaymentResolution.Status.PAID, null, success()));
		currentTime.set(NOW.plusSeconds(31));

		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.COMPLETED);
		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.SKIPPED);
		assertThat(paymentStatus()).isEqualTo("PAID");
		assertThat(paymentCount()).isEqualTo(1L);
		assertThat(jdbc.queryForObject("select transaction_ref from salary_payment where work_assignment_id = ?",
			String.class, assignmentId)).isEqualTo(TRANSACTION_REF);
		assertThat(jdbc.queryForObject("select payment_attempt_number from salary_payment where work_assignment_id = ?",
			Long.class, assignmentId)).isEqualTo(1L);
		verify(bank, times(1)).pay(argThat(request -> request.attemptNumber() == 1L),
			eq(EMPLOYER_ACCOUNT), eq(WORKER_ACCOUNT));
	}

	@Test
	@DisplayName("정리 응답이 끊긴 뒤 계좌 설정을 해제해도 재출금 없이 정리 결과를 회수한다")
	void recoversLostResolutionWithoutCurrentAccountSetting() {
		startRejectedPaymentAndReplaceGrant();
		when(bank.resolve(any(), anyString(), anyString()))
			.thenThrow(new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT))
			.thenReturn(retryAllowed());
		currentTime.set(NOW.plusSeconds(31));

		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.CONFIRMING);
		assertOriginalAttemptPreserved("WONBANK_RESOLUTION_TIMEOUT");

		jdbc.update("update wonbank_account_link set unlinked_at = ?, version = version + 1 where member_id = ?",
			NOW_UTC.plusSeconds(32), employerId);
		doThrow(new WonbankSalaryPaymentException(Reason.ATTEMPT_BLOCKED)).when(bank)
			.pay(any(), anyString(), anyString());
		currentTime.set(NOW.plusSeconds(62));

		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.RETRY_READY);
		assertRetryReady();
		verify(bank, times(2)).resolve(argThat(request -> request.attemptNumber() == 1L
			&& EMPLOYER_GRANT.equals(request.employerGrantRef())), eq(EMPLOYER_ACCOUNT), eq(WORKER_ACCOUNT));

		// 새 동의가 준비되지 않은 상태에서는 추가 지급 요청을 보내지 않는다.
		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.SKIPPED);
		verify(bank, times(1)).pay(any(), anyString(), anyString());
		assertThat(paymentStatus()).isEqualTo("READY");
	}

	@Test
	@DisplayName("다음 시도 저장 실패는 기존 요청을 롤백하고 차단된 이전 시도로 정리 결과를 다시 회수한다")
	void recoversAfterNextAttemptUpdateRollsBack() throws Exception {
		startRejectedPaymentAndReplaceGrant();
		when(bank.resolve(any(), anyString(), anyString())).thenReturn(retryAllowed());
		createNextAttemptFailureTrigger();
		currentTime.set(NOW.plusSeconds(31));

		assertThatThrownBy(() -> executions.execute(assignmentId)).isInstanceOf(RuntimeException.class);
		assertOriginalAttemptPreserved("WONBANK_SALARY_NOT_AUTHORIZED");
		assertThat(jdbc.queryForObject("select lease_token from salary_payment where work_assignment_id = ?",
			String.class, assignmentId)).isNotBlank();

		dropFailureTrigger();
		doThrow(new WonbankSalaryPaymentException(Reason.ATTEMPT_BLOCKED)).when(bank)
			.pay(any(), anyString(), anyString());
		currentTime.set(NOW.plusSeconds(92));

		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.RETRY_READY);
		assertRetryReady();
		verify(bank, times(2)).resolve(any(), eq(EMPLOYER_ACCOUNT), eq(WORKER_ACCOUNT));
	}

	@ParameterizedTest
	@CsvSource({"EMPLOYER, UNLINK", "WORKER, UNLINK", "EMPLOYER, EXPIRE", "WORKER, EXPIRE"})
	@DisplayName("최초 요청 유실 후 출금·수령 계좌를 해제하거나 만료시키면 유효한 옛 은행 동의로 재전송하지 않는다")
	void doesNotResendAfterLocalAccountBecomesUnavailable(String side, String change) {
		doThrow(new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT))
			.when(bank).pay(any(), anyString(), anyString());
		completions.complete(employerId, assignmentId);
		assertOriginalAttemptPreserved("WONBANK_TIMEOUT");

		currentTime.set(NOW.plusSeconds(1));
		long memberId = side.equals("EMPLOYER") ? employerId : workerId;
		makeAccountUnavailable(memberId, change);

		// 원뱅킹의 옛 동의는 여전히 유효해서 재전송하면 성공하도록 둔다.
		AtomicInteger newTransfers = new AtomicInteger();
		doAnswer(invocation -> {
			newTransfers.incrementAndGet();
			return success();
		}).when(bank).pay(any(), anyString(), anyString());
		when(bank.find(anyLong(), anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
		when(bank.resolve(any(), anyString(), anyString())).thenReturn(retryAllowed());
		currentTime.set(NOW.plusSeconds(31));

		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.RETRY_READY);
		assertRetryReady();
		assertThat(newTransfers.get()).isZero();
		verify(bank, times(1)).pay(any(), anyString(), anyString());
		verify(bank).resolve(argThat(request -> request.attemptNumber() == 1L
			&& EMPLOYER_GRANT.equals(request.employerGrantRef())
			&& WORKER_GRANT.equals(request.workerGrantRef())), eq(EMPLOYER_ACCOUNT), eq(WORKER_ACCOUNT));

		// 다음 시도도 계좌가 준비될 때까지 기다리고, 선점 없이 정상 재예약한다.
		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.SKIPPED);
		assertDeferredWithoutLease("READY", "SALARY_ACCOUNT_NOT_AVAILABLE", NOW_UTC.plusSeconds(61));
		assertThat(newTransfers.get()).isZero();
		assertThat(paymentCount()).isEqualTo(1L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"EMPLOYER", "WORKER"})
	@DisplayName("계좌 해제 후에도 이미 성공한 거래는 조회로 반영하고 출금이나 시도 정리를 하지 않는다")
	void recoversCommittedPaymentAfterAccountUnlink(String side) {
		doThrow(new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT))
			.when(bank).pay(any(), anyString(), anyString());
		completions.complete(employerId, assignmentId);
		currentTime.set(NOW.plusSeconds(1));
		salaryAccounts.remove(side.equals("EMPLOYER") ? employerId : workerId, 0L);
		when(bank.find(anyLong(), anyLong(), anyString(), anyString())).thenReturn(Optional.of(success()));
		currentTime.set(NOW.plusSeconds(31));

		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.COMPLETED);
		assertThat(paymentStatus()).isEqualTo("PAID");
		assertThat(paymentCount()).isEqualTo(1L);
		verify(bank, times(1)).pay(any(), anyString(), anyString());
		verify(bank, never()).resolve(any(), anyString(), anyString());
	}

	@ParameterizedTest
	@CsvSource({"EMPLOYER, UNLINK", "WORKER, UNLINK", "EMPLOYER, EXPIRE", "WORKER, EXPIRE"})
	@DisplayName("지급이 403으로 거절되고 현재 계좌도 없으면 실제 리더를 거쳐 정리 실패를 정상 재예약한다")
	void recordsRetryAfterRejectionWithNoAvailableAccount(String side, String change) {
		workCompletions.complete(employerId, assignmentId);
		doAnswer(invocation -> {
			// 사전 확인 이후 은행 거절 응답이 돌아오기 전에 계좌가 해제·만료된 상황이다.
			makeAccountUnavailable(side.equals("EMPLOYER") ? employerId : workerId, change);
			throw new WonbankSalaryPaymentException(Reason.NOT_AUTHORIZED);
		}).when(bank).pay(any(), anyString(), anyString());
		when(bank.resolve(any(), anyString(), anyString())).thenThrow(
			new WonbankCommunicationException(WonbankCommunicationException.Reason.TIMEOUT));

		// UnexpectedRollbackException 없이 결과 저장 트랜잭션까지 도달해야 한다.
		assertThat(executions.execute(assignmentId)).isEqualTo(Outcome.CONFIRMING);
		assertOriginalAttemptPreserved("WONBANK_RESOLUTION_TIMEOUT");
		assertDeferredWithoutLease("CONFIRMING", "WONBANK_RESOLUTION_TIMEOUT", NOW_UTC.plusSeconds(30));
		verify(bank).resolve(any(), eq(EMPLOYER_ACCOUNT), eq(WORKER_ACCOUNT));
	}

	private void makeAccountUnavailable(long memberId, String change) {
		if (change.equals("UNLINK")) {
			salaryAccounts.remove(memberId, 0L);
		} else {
			int updated = jdbc.update("""
				update wonbank_account_link set expires_at = ?, version = version + 1
				where member_id = ?
				""", LocalDateTime.ofInstant(currentTime.get(), ZoneOffset.UTC), memberId);
			assertThat(updated).isEqualTo(1);
		}
	}

	private void assertDeferredWithoutLease(String status, String error, LocalDateTime next) {
		jdbc.query("select * from salary_payment where work_assignment_id = ?", result -> {
			assertThat(result.next()).isTrue();
			assertThat(result.getString("status")).isEqualTo(status);
			assertThat(result.getString("last_error_code")).isEqualTo(error);
			assertThat(result.getObject("next_attempt_at", LocalDateTime.class)).isEqualTo(next);
			assertThat(result.getString("lease_token")).isNull();
			assertThat(result.getObject("lease_until")).isNull();
			assertThat(result.getString("transaction_ref")).isNull();
			return null;
		}, assignmentId);
	}

	private void startRejectedPaymentAndReplaceGrant() {
		doThrow(new WonbankSalaryPaymentException(Reason.NOT_AUTHORIZED)).when(bank)
			.pay(any(), anyString(), anyString());
		completions.complete(employerId, assignmentId);
		assertOriginalAttemptPreserved("WONBANK_SALARY_NOT_AUTHORIZED");
		int changed = jdbc.update("""
			update wonbank_account_link
			set grant_ref = ?, verified_at = ?, version = version + 1
			where member_id = ? and purpose = 'SALARY_PAYMENT'
			""", REPLACEMENT_GRANT, NOW_UTC.plusSeconds(1), employerId);
		assertThat(changed).isEqualTo(1);
		when(bank.find(anyLong(), anyLong(), anyString(), anyString())).thenReturn(Optional.empty());
	}

	private WonbankSalaryPaymentResolution retryAllowed() {
		return new WonbankSalaryPaymentResolution(assignmentId, 1L,
			WonbankSalaryPaymentResolution.Status.RETRY_ALLOWED, 2L, null);
	}

	private void assertOriginalAttemptPreserved(String errorCode) {
		jdbc.query("select * from salary_payment where work_assignment_id = ?", result -> {
			assertThat(result.next()).isTrue();
			assertThat(result.getString("status")).isEqualTo("CONFIRMING");
			assertThat(result.getLong("payment_attempt_number")).isEqualTo(1L);
			assertThat(result.getString("employer_grant_ref")).isEqualTo(EMPLOYER_GRANT);
			assertThat(result.getString("worker_grant_ref")).isEqualTo(WORKER_GRANT);
			assertThat(result.getObject("requested_at", LocalDateTime.class)).isEqualTo(NOW_UTC);
			assertThat(result.getString("transaction_ref")).isNull();
			assertThat(result.getString("last_error_code")).isEqualTo(errorCode);
			return null;
		}, assignmentId);
	}

	private void assertRetryReady() {
		jdbc.query("select * from salary_payment where work_assignment_id = ?", result -> {
			assertThat(result.next()).isTrue();
			assertThat(result.getString("status")).isEqualTo("READY");
			assertThat(result.getLong("payment_attempt_number")).isEqualTo(2L);
			assertThat(result.getLong("amount")).isEqualTo(AMOUNT);
			assertThat(result.getLong("employer_id")).isEqualTo(employerId);
			assertThat(result.getLong("worker_id")).isEqualTo(workerId);
			assertThat(result.getObject("work_completed_at_utc", LocalDateTime.class)).isEqualTo(NOW_UTC);
			for (String column : new String[] {"employer_account_ref", "worker_account_ref", "employer_grant_ref",
				"worker_grant_ref", "requested_at", "transaction_ref", "paid_at", "lease_token", "lease_until",
				"last_error_code"}) {
				assertThat(result.getObject(column)).as(column).isNull();
			}
			assertThat(result.getObject("next_attempt_at", LocalDateTime.class))
				.isEqualTo(LocalDateTime.ofInstant(currentTime.get(), ZoneOffset.UTC));
			return null;
		}, assignmentId);
		assertThat(paymentCount()).isEqualTo(1L);
	}

	private void createNextAttemptFailureTrigger() throws Exception {
		failureTrigger = "salary_attempt_fail_" + UUID.randomUUID().toString().replace("-", "");
		try (Connection connection = MySqlTestDatabase.rootConnection("farm_db");
			Statement statement = connection.createStatement()) {
			statement.execute("""
				create trigger %s before update on salary_payment for each row
				begin
					if NEW.work_assignment_id = %d and NEW.payment_attempt_number = 2 then
						signal sqlstate '45000' set message_text = 'salary next attempt update failure';
					end if;
				end
				""".formatted(failureTrigger, assignmentId));
		}
	}

	private void assertCommittedBeforeBankCall() throws Exception {
		assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

		// 별도 커넥션에서도 기록이 보여야 커밋된 것으로 판단한다.
		try (Connection connection = dataSource.getConnection(); PreparedStatement statement = connection.prepareStatement(
			"""
				select assignment.completed_at_utc,
				       payment.status,
				       payment.requested_at
				from work_assignment assignment
				join salary_payment payment
				  on payment.work_assignment_id = assignment.id
				where assignment.id = ?
				""")) {
			statement.setLong(1, assignmentId);

			try (ResultSet result = statement.executeQuery()) {
				assertThat(result.next()).isTrue();

				assertThat(result.getObject("completed_at_utc", LocalDateTime.class)).isEqualTo(NOW_UTC);

				assertThat(result.getString("status")).isEqualTo("CONFIRMING");

				assertThat(result.getObject("requested_at", LocalDateTime.class)).isEqualTo(NOW_UTC);
			}
		}
	}

	private void createFixture() {
		String suffix = UUID.randomUUID().toString();

		employerId = insert("""
			insert into member
				(login_id, password_hash, name, phone, role)
			values (?, ?, ?, ?, ?)
			""", "salary-flow-employer-" + suffix, "unused-test-password", "급여 테스트 고용주", "01000000001", "EMPLOYER");

		workerId = insert("""
			insert into member
				(login_id, password_hash, name, phone, role)
			values (?, ?, ?, ?, ?)
			""", "salary-flow-worker-" + suffix, "unused-test-password", "급여 테스트 근로자", "01000000002", "WORKER");

		createAccountLink(employerId, "SALARY_PAYMENT", EMPLOYER_ACCOUNT, EMPLOYER_GRANT);

		createAccountLink(workerId, "SALARY_RECEIVE", WORKER_ACCOUNT, WORKER_GRANT);

		postingId = insert("""
			insert into job_posting (
				employer_id, title, description,
				crop_code, work_type_code, work_location,
				default_headcount, default_daily_wage, time_zone
			) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
			""", employerId, "급여 지급 흐름 테스트", "통합 테스트", "CROP_TEST", null, "테스트 농장", 1, 200_000L, "Asia/Seoul");

		scheduleId = insert("""
			insert into work_schedule (
				job_posting_id, work_date,
				planned_start_at, planned_end_at, status
			) values (?, ?, ?, ?, ?)
			""", postingId, "2026-12-06", "2026-12-06 08:00:00", "2026-12-06 17:00:00", "OPEN");

		applicationId = insert("""
			insert into application
				(work_schedule_id, worker_id, status)
			values (?, ?, ?)
			""", scheduleId, workerId, "SELECTED");

		assignmentId = insert("""
				insert into work_assignment (
					application_id, confirmed_at, confirmed_at_utc,
					agreed_terms_version, agreed_work_date, agreed_time_zone,
					agreed_crop_code, agreed_work_type_code,
					agreed_start_at, agreed_end_at,
					agreed_daily_wage, agreed_work_location
				) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				""", applicationId, "2026-12-05 00:00:00", "2026-12-05 00:00:00", 1, "2026-12-06", "Asia/Seoul",
			"CROP_TEST", null, "2026-12-06 08:00:00", "2026-12-06 17:00:00", AMOUNT, "테스트 농장");
	}

	private void createAccountLink(long memberId, String purpose, String accountRef, String grantRef) {
		long memberLinkId = insert("""
			insert into wonbank_member_link (
				member_id, wonbank_link_id, verified_account_ref,
				linked_at, last_verified_at, version
			) values (?, ?, ?, ?, ?, 0)
			""", memberId, memberId + 1_000_000L, accountRef, NOW_UTC.minusMinutes(10), NOW_UTC.minusMinutes(10));

		insert("""
				insert into wonbank_account_link (
					member_id, member_link_id, purpose,
					account_ref, grant_ref, consent_version,
					linked_at, verified_at, version
				) values (?, ?, ?, ?, ?, 'v1', ?, ?, 0)
				""", memberId, memberLinkId, purpose, accountRef, grantRef, NOW_UTC.minusMinutes(5),
			NOW_UTC.minusMinutes(5));
	}

	private WonbankSalaryPaymentResult success() {
		return new WonbankSalaryPaymentResult(assignmentId, TRANSACTION_REF, EMPLOYER_ACCOUNT, WORKER_ACCOUNT, AMOUNT,
			"KRW", NOW.atOffset(ZoneOffset.ofHours(9)));
	}

	private String paymentStatus() {
		return jdbc.queryForObject("""
			select status from salary_payment
			where work_assignment_id = ?
			""", String.class, assignmentId);
	}

	private LocalDateTime completedAt() {
		return jdbc.queryForObject("""
			select completed_at_utc from work_assignment
			where id = ?
			""", (result, rowNumber) -> result.getObject("completed_at_utc", LocalDateTime.class), assignmentId);
	}

	private long paymentCount() {
		Long count = jdbc.queryForObject("""
			select count(*) from salary_payment
			where work_assignment_id = ?
			""", Long.class, assignmentId);

		if (count == null) {
			throw new IllegalStateException("지급 건수 조회 실패");
		}

		return count.longValue();
	}

	private long insert(String sql, Object... arguments) {
		KeyHolder holder = new GeneratedKeyHolder();

		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);

			for (int index = 0; index < arguments.length; index++) {
				statement.setObject(index + 1, arguments[index]);
			}

			return statement;
		}, holder);

		Number generated = holder.getKey();

		if (generated == null) {
			throw new IllegalStateException("테스트 데이터 ID 생성 실패");
		}

		return generated.longValue();
	}

	private void createFailureTrigger() throws Exception {
		failureTrigger = "salary_paid_fail_" + UUID.randomUUID().toString().replace("-", "");

		try (Connection connection = MySqlTestDatabase.rootConnection(
			"farm_db"); Statement statement = connection.createStatement()) {
			statement.execute("""
				create trigger %s
				before update on salary_payment
				for each row
				begin
					if NEW.work_assignment_id = %d
					   and NEW.status = 'PAID' then
						signal sqlstate '45000'
							set message_text = 'salary paid update failure';
					end if;
				end
				""".formatted(failureTrigger, assignmentId));
		}
	}

	private void dropFailureTrigger() throws Exception {
		if (failureTrigger == null) {
			return;
		}

		try (Connection connection = MySqlTestDatabase.rootConnection(
			"farm_db"); Statement statement = connection.createStatement()) {
			statement.execute("drop trigger if exists " + failureTrigger);
		}

		failureTrigger = null;
	}

	private long receiveSalaryCallback(long amount) {
		// 원뱅킹을 호출하는 완료 facade 대신 근무 완료와 지급 준비만 실행한다.
		workCompletions.complete(employerId, assignmentId);
		preparations.prepare(assignmentId).orElseThrow();

		callbackReceiver.receive(callbackEventRef, callbackJson.encode(salaryCallback(amount)));

		Long inboxId = jdbc.queryForObject("""
			select id from wonbank_callback_inbox
			where event_ref = ?
			""", Long.class, callbackEventRef);

		if (inboxId == null) {
			throw new IllegalStateException("콜백 수신 기록 생성 실패");
		}

		return inboxId.longValue();
	}

	private WonbankTransactionSucceededEvent salaryCallback(long amount) {
		return new WonbankTransactionSucceededEvent(1, callbackEventRef, "TRANSACTION_SUCCEEDED",
			NOW.atOffset(ZoneOffset.ofHours(9)), "FARM", TRANSACTION_REF, "SALARY", "salary:" + assignmentId,
			EMPLOYER_ACCOUNT, WORKER_ACCOUNT, amount, "KRW", "SUCCEEDED", NOW.atOffset(ZoneOffset.ofHours(9)));
	}

	private String callbackInboxStatus(long inboxId) {
		return jdbc.queryForObject("""
			select status from wonbank_callback_inbox
			where id = ?
			""", String.class, inboxId);
	}

	private void createInboxFailureTrigger(long inboxId) throws Exception {
		failureTrigger = "salary_inbox_fail_" + UUID.randomUUID().toString().replace("-", "");

		try (Connection connection = MySqlTestDatabase.rootConnection(
			"farm_db"); Statement statement = connection.createStatement()) {
			statement.execute("""
				create trigger %s
				before update on wonbank_callback_inbox
				for each row
				begin
					if NEW.id = %d
					   and NEW.status = 'PROCESSED' then
						signal sqlstate '45000'
							set message_text = 'callback inbox update failure';
					end if;
				end
				""".formatted(failureTrigger, inboxId));
		}
	}

	private static String key(int value) {
		byte[] bytes = new byte[32];
		Arrays.fill(bytes, (byte)value);
		return Base64.getEncoder().encodeToString(bytes);
	}
}
