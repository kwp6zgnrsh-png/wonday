package com.wonday.farm.salary.payment.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.wonday.farm.testsupport.MySqlTestDatabase;
import com.wonday.farm.work.dto.WorkCompletionResponse;
import com.wonday.farm.work.service.WorkCompletionService;

/* kwp6zgnrsh */
@Tag("integration")
@SpringBootTest(properties = "farm.wonbank.enabled=false")
@Import(MySqlTestDatabase.class)
@DisplayName("근무 완료와 급여 생성 MySQL 통합 테스트")
class SalaryPaymentCreationIntegrationTest {

	private static final Instant NOW = Instant.parse("2026-12-07T03:00:00Z");

	private static final LocalDateTime NOW_UTC = LocalDateTime.ofInstant(NOW, ZoneOffset.UTC);

	private static final long AGREED_WAGE = 120_000L;

	@Autowired
	private WorkCompletionService completions;

	@Autowired
	private JdbcTemplate jdbc;

	@MockitoBean(name = "workCompletionClock")
	private Clock completionClock;

	@MockitoBean(name = "farmWonbankClock")
	private Clock wonbankClock;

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
	}

	@BeforeEach
	void setUp() {
		when(completionClock.instant()).thenReturn(NOW);
		when(wonbankClock.instant()).thenReturn(NOW);

		String suffix = UUID.randomUUID().toString();

		employerId = insert("""
			insert into member (
				login_id, password_hash, name, phone, role
			) values (?, ?, ?, ?, ?)
			""", "salary-employer-" + suffix, "unused-test-password", "급여 테스트 고용주", "01000000001", "EMPLOYER");

		workerId = insert("""
			insert into member (
				login_id, password_hash, name, phone, role
			) values (?, ?, ?, ?, ?)
			""", "salary-worker-" + suffix, "unused-test-password", "급여 테스트 근로자", "01000000002", "WORKER");

		// 현재 공고의 일당과 확정 약정의 일당을 다르게 준비한다.
		postingId = insert("""
			insert into job_posting (
				employer_id,
				title,
				description,
				crop_code,
				work_type_code,
				work_location,
				default_headcount,
				default_daily_wage,
				time_zone
			) values (?, ?, ?, ?, ?, ?, ?, ?, ?)
			""", employerId, "급여 생성 테스트", "통합 테스트용 공고", "CROP_TEST", null, "테스트 농장", 1, 200_000L, "Asia/Seoul");

		scheduleId = insert("""
			insert into work_schedule (
				job_posting_id,
				work_date,
				planned_start_at,
				planned_end_at,
				status
			) values (?, ?, ?, ?, ?)
			""", postingId, "2026-12-06", "2026-12-06 08:00:00", "2026-12-06 17:00:00", "OPEN");

		applicationId = insert("""
			insert into application (
				work_schedule_id,
				worker_id,
				status
			) values (?, ?, ?)
			""", scheduleId, workerId, "SELECTED");

		assignmentId = insert("""
				insert into work_assignment (
					application_id,
					confirmed_at,
					confirmed_at_utc,
					agreed_terms_version,
					agreed_work_date,
					agreed_time_zone,
					agreed_crop_code,
					agreed_work_type_code,
					agreed_start_at,
					agreed_end_at,
					agreed_daily_wage,
					agreed_work_location
				) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
				""", applicationId, "2026-12-05 00:00:00", "2026-12-05 00:00:00", 1, "2026-12-06", "Asia/Seoul",
			"CROP_TEST", null, "2026-12-06 08:00:00", "2026-12-06 17:00:00", AGREED_WAGE, "테스트 농장");
	}

	@AfterEach
	void cleanUp() throws Exception {
		dropFailureTrigger();

		jdbc.update("delete from farm_notification where application_id = ?", applicationId);

		jdbc.update("delete from salary_payment where work_assignment_id = ?", assignmentId);

		jdbc.update("delete from work_assignment where id = ?", assignmentId);

		jdbc.update("delete from application where id = ?", applicationId);

		jdbc.update("delete from work_schedule where id = ?", scheduleId);

		jdbc.update("delete from job_posting where id = ?", postingId);

		jdbc.update("delete from member where id in (?, ?)", employerId, workerId);
	}

	@Test
	@DisplayName("근무 완료와 확정 약정 일당의 READY 지급 건을 함께 저장한다")
	void createsReadyPaymentWithCompletion() {
		WorkCompletionResponse response = completions.complete(employerId, assignmentId);

		assertThat(response.assignmentId()).isEqualTo(assignmentId);
		assertThat(response.completedAt().toInstant()).isEqualTo(NOW);
		assertThat(response.completedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));

		assertThat(completedAt()).isEqualTo(NOW_UTC);

		Long completedBy = jdbc.queryForObject("""
			select completed_by
			from work_assignment
			where id = ?
			""", Long.class, assignmentId);

		assertThat(completedBy).isEqualTo(employerId);
		assertThat(paymentCount()).isEqualTo(1L);

		jdbc.queryForObject("""
			select *
			from salary_payment
			where work_assignment_id = ?
			""", (result, rowNumber) -> {
			assertThat(result.getLong("employer_id")).isEqualTo(employerId);
			assertThat(result.getLong("worker_id")).isEqualTo(workerId);
			assertThat(result.getLong("amount")).isEqualTo(AGREED_WAGE);
			assertThat(result.getString("currency")).isEqualTo("KRW");
			assertThat(result.getString("status")).isEqualTo("READY");
			assertThat(result.getLong("payment_attempt_number")).isEqualTo(1L);

			assertThat(result.getObject("work_completed_at_utc", LocalDateTime.class)).isEqualTo(NOW_UTC);

			assertThat(result.getString("employer_account_ref")).isNull();
			assertThat(result.getString("worker_account_ref")).isNull();
			assertThat(result.getString("employer_grant_ref")).isNull();
			assertThat(result.getString("worker_grant_ref")).isNull();
			assertThat(result.getObject("requested_at")).isNull();
			assertThat(result.getString("transaction_ref")).isNull();

			return Boolean.TRUE;
		}, assignmentId);
	}

	@Test
	@DisplayName("같은 근무의 동시 완료 요청도 동일 완료 응답과 지급 한 건을 유지한다")
	void concurrentCompletionCreatesOnePayment() throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);

		try {
			Future<WorkCompletionResponse> first = executor.submit(() -> {
				ready.countDown();

				if (!start.await(5, TimeUnit.SECONDS)) {
					throw new IllegalStateException("동시 요청 시작 대기 실패");
				}

				return completions.complete(employerId, assignmentId);
			});

			Future<WorkCompletionResponse> second = executor.submit(() -> {
				ready.countDown();

				if (!start.await(5, TimeUnit.SECONDS)) {
					throw new IllegalStateException("동시 요청 시작 대기 실패");
				}

				return completions.complete(employerId, assignmentId);
			});

			assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
			start.countDown();

			WorkCompletionResponse firstResponse = first.get(15, TimeUnit.SECONDS);

			WorkCompletionResponse secondResponse = second.get(15, TimeUnit.SECONDS);

			assertThat(secondResponse).isEqualTo(firstResponse);
			assertThat(paymentCount()).isEqualTo(1L);
			assertThat(completedAt()).isEqualTo(NOW_UTC);
		} finally {
			start.countDown();
			executor.shutdownNow();
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("급여 INSERT 실패 시 근무 완료와 지급 건을 롤백하고 재요청으로 복구한다")
	void rollsBackCompletionWhenPaymentInsertFails() throws Exception {
		createFailureTrigger();

		assertThatThrownBy(() -> completions.complete(employerId, assignmentId)).isInstanceOf(RuntimeException.class);

		assertThat(completedAt()).isNull();
		assertThat(paymentCount()).isZero();

		Long completedBy = jdbc.queryForObject("""
			select completed_by
			from work_assignment
			where id = ?
			""", Long.class, assignmentId);

		assertThat(completedBy).isNull();

		dropFailureTrigger();

		completions.complete(employerId, assignmentId);

		assertThat(completedAt()).isEqualTo(NOW_UTC);
		assertThat(paymentCount()).isEqualTo(1L);
	}

	@Test
	@DisplayName("배포 전에 완료된 근무에는 재요청만으로 지급 건을 생성하지 않는다")
	void doesNotAutomaticallyBackfillCompletedWork() {
		LocalDateTime previousCompletion = NOW_UTC.minusDays(1);

		jdbc.update("""
			update work_assignment
			set completed_at_utc = ?, completed_by = ?
			where id = ?
			""", previousCompletion, employerId, assignmentId);

		WorkCompletionResponse response = completions.complete(employerId, assignmentId);

		assertThat(response.completedAt().toInstant()).isEqualTo(previousCompletion.toInstant(ZoneOffset.UTC));

		assertThat(completedAt()).isEqualTo(previousCompletion);
		assertThat(paymentCount()).isZero();
	}

	private LocalDateTime completedAt() {
		return jdbc.queryForObject("""
			select completed_at_utc
			from work_assignment
			where id = ?
			""", (result, rowNumber) -> result.getObject("completed_at_utc", LocalDateTime.class), assignmentId);
	}

	private long paymentCount() {
		Long count = jdbc.queryForObject("""
			select count(*)
			from salary_payment
			where work_assignment_id = ?
			""", Long.class, assignmentId);

		if (count == null) {
			throw new IllegalStateException("급여 지급 건수 조회 실패");
		}

		return count.longValue();
	}

	private long insert(String sql, Object... arguments) {
		KeyHolder keyHolder = new GeneratedKeyHolder();

		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);

			for (int index = 0; index < arguments.length; index++) {
				statement.setObject(index + 1, arguments[index]);
			}

			return statement;
		}, keyHolder);

		Number generatedKey = keyHolder.getKey();

		if (generatedKey == null) {
			throw new IllegalStateException("테스트 데이터 ID 생성 실패");
		}

		return generatedKey.longValue();
	}

	private void createFailureTrigger() throws Exception {
		failureTrigger = "salary_payment_fail_" + UUID.randomUUID().toString().replace("-", "");

		// 트리거 생성에만 격리 테스트 컨테이너의 root 접속을 사용한다.
		try (Connection connection = MySqlTestDatabase.rootConnection(
			"farm_db"); Statement statement = connection.createStatement()) {
			statement.execute("""
				create trigger %s
				before insert on salary_payment
				for each row
				begin
					if NEW.work_assignment_id = %d then
						signal sqlstate '45000'
							set message_text = 'salary payment insert failure';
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

	private static String key(int value) {
		byte[] bytes = new byte[32];
		Arrays.fill(bytes, (byte)value);
		return Base64.getEncoder().encodeToString(bytes);
	}
}