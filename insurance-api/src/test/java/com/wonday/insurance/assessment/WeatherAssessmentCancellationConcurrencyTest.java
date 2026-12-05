package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.*;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.wonday.insurance.assessment.WeatherAssessmentRecoveryFixtures.Fixture;
import com.wonday.insurance.assessment.WeatherAssessmentResultProcessor.ProcessingOutcome;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.assessment.enabled=false", "insurance.farm.polling.enabled=false",
	"spring.rabbitmq.password=unused-test-password"})
@Import(WeatherAssessmentRecoveryIntegrationTest.TestConfig.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("기상 계산 작업 종료와 결과 반영 경합 통합 테스트")
class WeatherAssessmentCancellationConcurrencyTest {

	private static final String REASON = "DB 장애 확인 후 종료";

	@Autowired
	private WeatherAssessmentCancellationService cancellations;

	@Autowired
	private WeatherAssessmentRequestService requests;

	@Autowired
	private WeatherAssessmentResultProcessor processor;

	@Autowired
	private WeatherAssessmentJobRepository jobs;

	@Autowired
	private WeatherAssessmentJson json;

	@Autowired
	private ObjectMapper objectMapper;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private PlatformTransactionManager transactionManager;

	private Fixture fixture;
	private String requestId;

	@BeforeEach
	void setUp() {
		fixture = new WeatherAssessmentRecoveryFixtures(jdbc, objectMapper).create();

		requestId = UUID.randomUUID().toString();

		requests.create(fixture.adminId(), fixture.claimId(), requestId);
	}

	@Test
	@DisplayName("종료 트랜잭션이 먼저 잠금을 얻으면 결과는 종료 커밋 후 원본만 보관한다")
	void cancellationWins() throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);

		CountDownLatch cancellationPendingCommit = new CountDownLatch(1);

		CountDownLatch releaseCancellation = new CountDownLatch(1);

		CountDownLatch resultStarted = new CountDownLatch(1);

		ReceivedWeatherAssessmentResult received = calculated();

		try {
			Future<WeatherAssessmentJobResponse> cancellation = executor.submit(() -> transaction().execute(status -> {
				WeatherAssessmentJobResponse response = cancellations.cancel(fixture.adminId(), requestId, REASON);

				// 종료 변경은 flush됐지만 아직 커밋하지 않는다.
				cancellationPendingCommit.countDown();

				await(releaseCancellation);

				return response;
			}));

			assertThat(cancellationPendingCommit.await(10, TimeUnit.SECONDS)).isTrue();

			Future<ProcessingOutcome> result = executor.submit(() -> {
				resultStarted.countDown();
				return processor.process(received);
			});

			assertThat(resultStarted.await(10, TimeUnit.SECONDS)).isTrue();

			// 결과 처리는 종료 트랜잭션의 청구 잠금 해제를 기다려야 한다.
			assertThatThrownBy(() -> result.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

			releaseCancellation.countDown();

			WeatherAssessmentJobResponse response = cancellation.get(20, TimeUnit.SECONDS);

			assertThat(response).isNotNull();
			assertThat(response.status()).isEqualTo("CANCELLED");

			assertThat(result.get(20, TimeUnit.SECONDS)).isEqualTo(ProcessingOutcome.IGNORED);

			WeatherAssessmentJob stored = storedJob();

			assertThat(stored.getStatus()).isEqualTo("CANCELLED");
			assertThat(stored.getAssessmentId()).isNull();
			assertThat(stored.getCancellationReason()).isEqualTo(REASON);
			assertThat(stored.getCancelledByMemberId()).isEqualTo(fixture.adminId());
			assertThat(stored.getCompletedAt()).isEqualTo(stored.getCancelledAt());

			assertThat(stored.getResultFingerprint()).isEqualTo(received.fingerprint());
			assertThat(stored.getResultReceivedAt()).isNotNull();

			assertThat(assessmentCount()).isZero();

			assertThat(processor.process(received)).isEqualTo(ProcessingOutcome.DUPLICATE);

			assertThat(assessmentCount()).isZero();
		} finally {
			releaseCancellation.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("종료가 관리자 잠금을 기다리는 동안 결과가 확정되면 종료는 거절한다")
	void resultWins() throws Exception {
		ExecutorService executor = Executors.newFixedThreadPool(2);

		CountDownLatch administratorLocked = new CountDownLatch(1);
		CountDownLatch releaseAdministrator = new CountDownLatch(1);
		CountDownLatch cancellationStarted = new CountDownLatch(1);

		try {
			Future<Void> locker = executor.submit(() -> {
				transaction().executeWithoutResult(status -> {
					Long lockedId = jdbc.queryForObject("""
						select id
						from member
						where id = ?
						for update
						""", Long.class, fixture.adminId());

					assertThat(lockedId).isEqualTo(fixture.adminId());

					administratorLocked.countDown();
					await(releaseAdministrator);
				});

				return null;
			});

			assertThat(administratorLocked.await(10, TimeUnit.SECONDS)).isTrue();

			Future<String> cancellation = executor.submit(() -> {
				cancellationStarted.countDown();

				try {
					cancellations.cancel(fixture.adminId(), requestId, REASON);

					return "CANCELLED";
				} catch (WeatherAssessmentRequestException exception) {
					return exception.getErrorCode();
				}
			});

			assertThat(cancellationStarted.await(10, TimeUnit.SECONDS)).isTrue();

			// 종료 서비스는 최초 관리자 행 잠금에서 대기한다.
			assertThatThrownBy(() -> cancellation.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

			// 결과 처리는 관리자 행을 잠그지 않으므로 먼저 커밋할 수 있다.
			assertThat(processor.process(calculated())).isEqualTo(ProcessingOutcome.APPLIED);

			Long assessmentId = storedJob().getAssessmentId();

			assertThat(assessmentId).isNotNull();

			releaseAdministrator.countDown();

			locker.get(20, TimeUnit.SECONDS);

			assertThat(cancellation.get(20, TimeUnit.SECONDS)).isEqualTo("ASSESSMENT_NOT_CANCELLABLE");

			WeatherAssessmentJob stored = storedJob();

			assertThat(stored.getStatus()).isEqualTo("CALCULATED");
			assertThat(stored.getAssessmentId()).isEqualTo(assessmentId);
			assertThat(stored.getCancelledAt()).isNull();
			assertThat(stored.getCancelledByMemberId()).isNull();
			assertThat(stored.getCancellationReason()).isNull();

			assertThat(assessmentCount()).isEqualTo(1);
		} finally {
			releaseAdministrator.countDown();
			executor.shutdownNow();
			executor.awaitTermination(10, TimeUnit.SECONDS);
		}
	}

	private TransactionTemplate transaction() {
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);

		// 종료 서비스의 격리 수준과 일치시킨다.
		transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);

		return transaction;
	}

	private void await(CountDownLatch latch) {
		try {
			if (!latch.await(20, TimeUnit.SECONDS)) {
				throw new IllegalStateException("경합 테스트 대기 시간이 초과됐습니다.");
			}
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();

			throw new IllegalStateException("경합 테스트 대기가 중단됐습니다.", exception);
		}
	}

	private WeatherAssessmentJob storedJob() {
		return jobs.findByRequestId(requestId).orElseThrow();
	}

	private long assessmentCount() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from risk_assessment
			where claim_case_id = ?
			""", Long.class, fixture.claimId()));
	}

	private ReceivedWeatherAssessmentResult calculated() {
		String payload = """
			{
			  "request_id": "%s",
			  "claim_case_id": %d,
			  "target_index": "R1",
			  "status": "CALCULATED",
			  "score": 75,
			  "reason": null,
			  "component_scores": {
			    "S_R": 60,
			    "S_W": 80,
			    "S_AI1": 90
			  },
			  "data_quality": {
			    "missing_features": [],
			    "hold_reason": null,
			    "work_expected_intervals": 54,
			    "work_rain_valid_intervals": 54,
			    "prior_rain_valid_intervals": 144,
			    "work_wind_valid_intervals": 54,
			    "work_temperature_valid_intervals": 0,
			    "work_humidity_valid_intervals": 0,
			    "work_heat_valid_intervals": 0
			  },
			  "model_reference": {
			    "algorithm": "FrozenECOD_training_frozen_v1",
			    "model_manifest_sha256": "%s",
			    "weights_sha256": "%s",
			    "threshold_reference_version": "recovery-test-v1",
			    "decision_policy_version": "recovery-test-v1"
			  }
			}
			""".formatted(requestId, fixture.claimId(), "a".repeat(64), "b".repeat(64));

		JsonNode body = objectMapper.readTree(payload);

		WeatherAssessmentResult result = objectMapper.readerFor(WeatherAssessmentResult.class).readValue(body);

		return new ReceivedWeatherAssessmentResult(result, body, payload, json.fingerprint(payload));
	}
}