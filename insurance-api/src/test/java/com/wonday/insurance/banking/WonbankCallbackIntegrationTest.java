package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/* kwp6zgnrsh */
@SpringBootTest(properties = {"insurance.wonbank.enabled=false",
	"insurance.wonbank.callback-token=wonbank-callback-integration-test-token",
	"insurance.payout.recovery-enabled=false", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("원뱅킹 콜백 수신 API MySQL 통합 테스트")
class WonbankCallbackIntegrationTest {

	private static final String PATH = "/api/internal/wonbank/transaction-events";

	private static final String TOKEN = "wonbank-callback-integration-test-token";

	private static final Instant NOW = Instant.parse("2026-12-06T03:00:00Z");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ObjectMapper json;

	@Autowired
	private WonbankCallbackCandidateReader candidates;

	@Autowired
	private WonbankCallbackRetryStore retries;

	@Autowired
	private WonbankCallbackInboxProcessor processor;

	@MockitoBean
	private Clock clock;

	private String eventRef;
	private String transactionRef;

	@BeforeEach
	void setUp() {
		when(clock.instant()).thenReturn(NOW);

		eventRef = UUID.randomUUID().toString();
		transactionRef = UUID.randomUUID().toString();
	}

	@Test
	@DisplayName("유효한 콜백은 CSRF 없이 수신함에 커밋하고 204를 반환한다")
	void receivesCallbackWithoutCsrf() throws Exception {
		send(eventRef, payload()).andExpect(status().isNoContent())
			.andExpect(header().string("Cache-Control", "no-store"));

		Map<String, Object> saved = inbox();

		assertThat(saved.get("event_ref")).isEqualTo(eventRef);
		assertThat(saved.get("transaction_ref")).isEqualTo(transactionRef);
		assertThat(saved.get("transaction_type")).isEqualTo("CLAIM_PAYOUT");
		assertThat(saved.get("business_reference")).isEqualTo("claim-payout:100");
		assertThat(saved.get("status")).isEqualTo("PENDING");
		assertThat(saved.get("processed_at")).isNull();
		assertThat(((Number)saved.get("attempt_count")).longValue()).isZero();

		assertThat(saved.get("payload_sha256").toString()).matches("[0-9a-f]{64}");

		assertThat(count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("동일 이벤트 재수신은 상태와 버전을 변경하지 않는다")
	void acceptsDuplicateWithoutMutation() throws Exception {
		String payload = payload();

		send(eventRef, payload).andExpect(status().isNoContent());

		Map<String, Object> before = inbox();

		send(eventRef, payload).andExpect(status().isNoContent());

		assertThat(inbox()).isEqualTo(before);
		assertThat(count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("JSON 필드 순서와 동일 순간의 시간대 표기가 달라도 중복으로 처리한다")
	void acceptsSemanticallyIdenticalEvent() throws Exception {
		send(eventRef, payload()).andExpect(status().isNoContent());

		Map<String, Object> before = inbox();

		ObjectNode reordered = event();

		// 이벤트 ID를 마지막 필드로 이동한다.
		reordered.remove("eventRef");
		reordered.put("eventRef", eventRef);

		// +09:00과 같은 순간을 UTC로 표현한다.
		reordered.put("occurredAt", "2026-12-06T03:00:00Z");
		reordered.put("completedAt", "2026-12-06T03:00:00Z");

		send(eventRef, json.writeValueAsString(reordered)).andExpect(status().isNoContent());

		assertThat(inbox()).isEqualTo(before);
		assertThat(count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("동일 이벤트 ID의 금액이 다르면 409를 반환하고 기존 내용을 유지한다")
	void rejectsDifferentPayloadForSameEvent() throws Exception {
		send(eventRef, payload()).andExpect(status().isNoContent());

		Map<String, Object> before = inbox();

		ObjectNode changed = event();
		changed.put("amount", 99_610L);

		send(eventRef, json.writeValueAsString(changed)).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("CALLBACK_EVENT_CONFLICT"));

		assertThat(inbox()).isEqualTo(before);
		assertThat(count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("같은 이벤트가 동시에 도착해도 한 건만 저장하고 모두 정상 응답한다")
	void acceptsConcurrentDuplicate() throws Exception {
		String payload = payload();

		CountDownLatch start = new CountDownLatch(1);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try {
			Future<Integer> first = executor.submit(() -> {
				await(start);

				return send(eventRef, payload).andReturn().getResponse().getStatus();
			});

			Future<Integer> second = executor.submit(() -> {
				await(start);

				return send(eventRef, payload).andReturn().getResponse().getStatus();
			});

			start.countDown();

			assertThat(List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS))).containsExactly(204,
				204);

			assertThat(count()).isEqualTo(1L);
		} finally {
			executor.shutdownNow();
			executor.awaitTermination(5, TimeUnit.SECONDS);
		}
	}

	@Test
	@DisplayName("헤더 이벤트 ID와 본문 이벤트 ID가 다르면 저장하지 않는다")
	void rejectsHeaderBodyMismatch() throws Exception {
		send(UUID.randomUUID().toString(), payload()).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_CALLBACK"));

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("이벤트 키 헤더가 없거나 중복되면 저장하지 않는다")
	void rejectsMissingOrDuplicateEventKey() throws Exception {
		mvc.perform(post(PATH).header("Authorization", "Bearer " + TOKEN)
			.contentType(MediaType.APPLICATION_JSON)
			.content(payload())).andExpect(status().isBadRequest());

		mvc.perform(post(PATH).header("Authorization", "Bearer " + TOKEN)
			.header("Idempotency-Key", eventRef, eventRef)
			.contentType(MediaType.APPLICATION_JSON)
			.content(payload())).andExpect(status().isBadRequest());

		assertThat(count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"Bearer wrong-token", "Basic wrong-token", "Bearer "})
	@DisplayName("잘못된 서버 토큰은 본문 처리 전에 401로 거절한다")
	void rejectsInvalidToken(String authorization) throws Exception {
		mvc.perform(post(PATH).header("Authorization", authorization)
				.header("Idempotency-Key", eventRef)
				.contentType(MediaType.APPLICATION_JSON)
				.content(payload()))
			.andExpect(status().isUnauthorized())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.code").value("INVALID_SERVICE_TOKEN"));

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("인증 헤더가 없거나 중복되면 401로 거절한다")
	void rejectsMissingOrDuplicateAuthorization() throws Exception {
		mvc.perform(
				post(PATH).header("Idempotency-Key", eventRef).contentType(MediaType.APPLICATION_JSON).content(payload()))
			.andExpect(status().isUnauthorized());

		mvc.perform(post(PATH).header("Authorization", "Bearer " + TOKEN, "Bearer " + TOKEN)
			.header("Idempotency-Key", eventRef)
			.contentType(MediaType.APPLICATION_JSON)
			.content(payload())).andExpect(status().isUnauthorized());

		assertThat(count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {"28460.75", "28460.0", "\"28460\"", "null", "9223372036854775808"})
	@DisplayName("금액이 양의 정수 long이 아니면 저장하지 않는다")
	void rejectsInvalidAmount(String amountToken) throws Exception {
		String invalid = payload().replace("\"amount\":28460", "\"amount\":" + amountToken);

		send(eventRef, invalid).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_CALLBACK"));

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("지원하지 않는 Content-Type과 Accept는 저장 전에 거절한다")
	void rejectsUnsupportedMediaTypes() throws Exception {
		mvc.perform(post(PATH).header("Authorization", "Bearer " + TOKEN)
			.header("Idempotency-Key", eventRef)
			.contentType(MediaType.TEXT_PLAIN)
			.content(payload())).andExpect(status().isUnsupportedMediaType());

		mvc.perform(post(PATH).header("Authorization", "Bearer " + TOKEN)
			.header("Idempotency-Key", eventRef)
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_XML)
			.content(payload())).andExpect(status().isNotAcceptable());

		assertThat(count()).isZero();
	}

	@Test
	@DisplayName("수신함 INSERT 실패는 503을 반환하고 성공 수신으로 처리하지 않는다")
	void returnsUnavailableWhenInsertFails() throws Exception {
		String triggerName = "fail_callback_" + UUID.randomUUID().toString().replace("-", "");

		jdbc.execute("""
			CREATE TRIGGER %s
			BEFORE INSERT ON wonbank_callback_inbox
			FOR EACH ROW
			BEGIN
			    IF NEW.event_ref = '%s' THEN
			        SIGNAL SQLSTATE '45000'
			            SET MESSAGE_TEXT = 'forced-callback-insert-failure';
			    END IF;
			END
			""".formatted(triggerName, eventRef));

		try {
			send(eventRef, payload()).andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("CALLBACK_STORAGE_UNAVAILABLE"));

			assertThat(count()).isZero();
		} finally {
			jdbc.execute("DROP TRIGGER IF EXISTS " + triggerName);
		}

		// DB 오류가 해소되면 같은 이벤트를 다시 수신할 수 있다.
		send(eventRef, payload()).andExpect(status().isNoContent());

		assertThat(count()).isEqualTo(1L);
	}

	@Test
	@DisplayName("수신 직후 이벤트는 처리 후보에 포함된다")
	void selectsReceivedEvent() throws Exception {
		send(eventRef, payload()).andExpect(status().isNoContent());

		long inboxId = ((Number)inbox().get("id")).longValue();

		assertThat(candidates.findCandidates(1000)).contains(inboxId);
	}

	@Test
	@DisplayName("재예약 시각 전에는 제외하고 동일 시각부터 후보에 포함한다")
	void selectsEventAtRetryTime() throws Exception {
		send(eventRef, payload()).andExpect(status().isNoContent());

		long inboxId = ((Number)inbox().get("id")).longValue();

		retries.defer(inboxId);

		assertThat(candidates.findCandidates(1000)).doesNotContain(inboxId);

		when(clock.instant()).thenReturn(NOW.plusSeconds(29));

		assertThat(candidates.findCandidates(1000)).doesNotContain(inboxId);

		when(clock.instant()).thenReturn(NOW.plusSeconds(30));

		assertThat(candidates.findCandidates(1000)).contains(inboxId);
	}

	@Test
	@DisplayName("재시도 간격을 늘리되 최대 300초를 유지한다")
	void increasesRetryDelayUpToLimit() throws Exception {
		send(eventRef, payload()).andExpect(status().isNoContent());

		long inboxId = ((Number)inbox().get("id")).longValue();

		long[] delays = {30L, 60L, 120L, 240L, 300L, 300L};
		Instant current = NOW;

		for (int index = 0; index < delays.length; index++) {
			when(clock.instant()).thenReturn(current);

			retries.defer(inboxId);

			LocalDateTime expectedNext = LocalDateTime.ofInstant(current.plusSeconds(delays[index]), ZoneOffset.UTC);

			assertThat(jdbc.queryForObject("""
				select next_attempt_at
				from wonbank_callback_inbox
				where id = ?
				""", LocalDateTime.class, inboxId)).isEqualTo(expectedNext);

			assertThat(jdbc.queryForObject("""
				select attempt_count
				from wonbank_callback_inbox
				where id = ?
				""", Long.class, inboxId)).isEqualTo((long)index + 1L);

			current = current.plusSeconds(delays[index]);
		}
	}

	@Test
	@DisplayName("이미 재예약된 이벤트의 시각·횟수·버전을 반복 호출로 변경하지 않는다")
	void preservesExistingRetryReservation() throws Exception {
		send(eventRef, payload()).andExpect(status().isNoContent());

		long inboxId = ((Number)inbox().get("id")).longValue();

		retries.defer(inboxId);

		Map<String, Object> before = inbox();

		when(clock.instant()).thenReturn(NOW.plusSeconds(10));

		retries.defer(inboxId);

		assertThat(inbox()).isEqualTo(before);
	}

	@Test
	@DisplayName("처리 완료 이벤트는 후보에서 제외하고 재예약으로 변경하지 않는다")
	void excludesProcessedEvent() throws Exception {
		send(eventRef, payload()).andExpect(status().isNoContent());

		long inboxId = ((Number)inbox().get("id")).longValue();

		// 후보 조회와 재예약 조건을 검증하기 위한 완료 상태 데이터다.
		jdbc.update("""
			update wonbank_callback_inbox
			set status = 'PROCESSED',
			    processed_at = ?,
			    version = version + 1
			where id = ?
			""", LocalDateTime.ofInstant(NOW, ZoneOffset.UTC), inboxId);

		Map<String, Object> before = inbox();

		assertThat(candidates.findCandidates(1000)).doesNotContain(inboxId);

		retries.defer(inboxId);

		assertThat(inbox()).isEqualTo(before);
	}

	@Test
	@DisplayName("1원 입금 성공은 기록하되 회원 연결과 금융거래 상태를 변경하지 않는다")
	void recordsOneWonDepositWithoutCompletingVerification() throws Exception {
		Map<String, Long> before = bankingRecordCounts();

		ObjectNode event = event();

		event.put("transactionType", "ONE_WON_VERIFICATION");
		event.put("businessReference", UUID.randomUUID().toString());
		event.put("amount", 1L);

		String payload = json.writeValueAsString(event);

		send(eventRef, payload)
			.andExpect(status().isNoContent());

		long inboxId = ((Number)inbox().get("id")).longValue();

		assertThat(processor.process(inboxId)).isTrue();

		Map<String, Object> processed = inbox();

		assertThat(processed.get("status")).isEqualTo("PROCESSED");
		assertThat(processed.get("processed_at")).isNotNull();
		assertThat(processed.get("transaction_type"))
			.isEqualTo("ONE_WON_VERIFICATION");

		assertThat(bankingRecordCounts()).isEqualTo(before);

		// 처리된 이벤트를 다시 수신·처리해도 기록과 버전을 유지한다.
		send(eventRef, payload)
			.andExpect(status().isNoContent());

		assertThat(processor.process(inboxId)).isTrue();

		assertThat(inbox()).isEqualTo(processed);
		assertThat(bankingRecordCounts()).isEqualTo(before);
	}

	@Test
	@DisplayName("1원 인증 종류의 콜백 금액이 1원이 아니면 저장하지 않는다")
	void rejectsInvalidOneWonAmount() throws Exception {
		ObjectNode event = event();

		event.put("transactionType", "ONE_WON_VERIFICATION");
		event.put("businessReference", UUID.randomUUID().toString());
		event.put("amount", 2L);

		send(eventRef, json.writeValueAsString(event))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("INVALID_CALLBACK"));

		assertThat(count()).isZero();
	}

	private Map<String, Long> bankingRecordCounts() {
		return Map.of(
			"memberLinks",
			tableCount("wonbank_member_link"),

			"accountLinks",
			tableCount("wonbank_account_link"),

			"premiumBills",
			tableCount("premium_bill"),

			"insurancePayouts",
			tableCount("insurance_payout")
		);
	}

	private long tableCount(String table) {
		// 테스트 내부에서 지정한 테이블 이름만 사용한다.
		return Objects.requireNonNull(
			jdbc.queryForObject(
				"select count(*) from " + table,
				Long.class
			)
		);
	}

	private org.springframework.test.web.servlet.ResultActions send(String key, String payload) throws Exception {
		return mvc.perform(post(PATH).header("Authorization", "Bearer " + TOKEN)
			.header("Idempotency-Key", key)
			.contentType(MediaType.APPLICATION_JSON)
			.accept(MediaType.APPLICATION_JSON)
			.content(payload));
	}

	private String payload() {
		return json.writeValueAsString(event());
	}

	private ObjectNode event() {
		ObjectNode event = json.createObjectNode();

		event.put("schemaVersion", 1);
		event.put("eventRef", eventRef);
		event.put("eventType", "TRANSACTION_SUCCEEDED");
		event.put("occurredAt", "2026-12-06T12:00:00+09:00");
		event.put("clientService", "INSURANCE");
		event.put("transactionRef", transactionRef);
		event.put("transactionType", "CLAIM_PAYOUT");
		event.put("businessReference", "claim-payout:100");
		event.put("sourceAccountRef", "11111111-1111-4111-8111-111111111111");
		event.put("destinationAccountRef", "22222222-2222-4222-8222-222222222222");
		event.put("amount", 28_460L);
		event.put("currency", "KRW");
		event.put("status", "SUCCEEDED");
		event.put("completedAt", "2026-12-06T12:00:00+09:00");

		return event;
	}

	private Map<String, Object> inbox() {
		return jdbc.queryForMap("""
			select *
			from wonbank_callback_inbox
			where event_ref = ?
			""", eventRef);
	}

	private long count() {
		return Objects.requireNonNull(jdbc.queryForObject("""
			select count(*)
			from wonbank_callback_inbox
			where event_ref = ?
			""", Long.class, eventRef));
	}

	private void await(CountDownLatch start) throws InterruptedException {
		if (!start.await(10, TimeUnit.SECONDS)) {
			throw new IllegalStateException("동시 실행 대기 시간 초과");
		}
	}
}