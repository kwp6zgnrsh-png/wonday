package com.wonday.farm.banking.callback.serialization;

import static org.assertj.core.api.Assertions.*;

import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.callback.dto.WonbankTransactionSucceededEvent;

import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@DisplayName("농업 원뱅킹 콜백 JSON 검증과 지문 단위 테스트")
class WonbankCallbackJsonTest {

	private static final String EVENT_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String TRANSACTION_REF = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

	private static final String SOURCE_ACCOUNT = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";

	private static final String DESTINATION_ACCOUNT = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";

	private static final String VERIFICATION_REF = "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee";

	private static final String TIME = "2026-12-07T12:00:01.123456+09:00";

	private static final String UTC_TIME = "2026-12-07T03:00:01.123456Z";

	// Python hashlib로 고정된 v1 입력을 독립적으로 계산한 값.
	private static final String EXPECTED_V1_FINGERPRINT = "1009d5086040ba0f8e0cf4fc234b6e858097cbfeb35b1988fbf456b67fde26eb";

	private static final String SUCCESS = """
		{
		  "schemaVersion": 1,
		  "eventRef": "%s",
		  "eventType": "TRANSACTION_SUCCEEDED",
		  "occurredAt": "%s",
		  "clientService": "FARM",
		  "transactionRef": "%s",
		  "transactionType": "SALARY",
		  "businessReference": "salary:31",
		  "sourceAccountRef": "%s",
		  "destinationAccountRef": "%s",
		  "amount": 120000,
		  "currency": "KRW",
		  "status": "SUCCEEDED",
		  "completedAt": "%s"
		}
		""".formatted(EVENT_REF, TIME, TRANSACTION_REF, SOURCE_ACCOUNT, DESTINATION_ACCOUNT, TIME);

	private final WonbankCallbackJson json = new WonbankCallbackJson(new ObjectMapper());

	@Test
	@DisplayName("농업 급여 성공 이벤트를 읽고 시각을 동일 순간의 UTC로 정규화한다")
	void readsSalaryEvent() {
		WonbankTransactionSucceededEvent event = json.read(SUCCESS);

		assertThat(event.schemaVersion()).isEqualTo(1);
		assertThat(event.eventRef()).isEqualTo(EVENT_REF);
		assertThat(event.transactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(event.clientService()).isEqualTo("FARM");
		assertThat(event.transactionType()).isEqualTo("SALARY");
		assertThat(event.workAssignmentId()).isEqualTo(31L);
		assertThat(event.sourceAccountRef()).isEqualTo(SOURCE_ACCOUNT);
		assertThat(event.destinationAccountRef()).isEqualTo(DESTINATION_ACCOUNT);
		assertThat(event.amount()).isEqualTo(120_000L);
		assertThat(event.currency()).isEqualTo("KRW");
		assertThat(event.status()).isEqualTo("SUCCEEDED");
		assertThat(event.occurredAt()).isEqualTo(OffsetDateTime.parse(UTC_TIME));
		assertThat(event.completedAt()).isEqualTo(OffsetDateTime.parse(UTC_TIME));
	}

	@Test
	@DisplayName("v1 이벤트 지문은 독립적으로 계산한 고정 SHA-256과 일치한다")
	void matchesFixedV1Fingerprint() {
		WonbankTransactionSucceededEvent event = json.read(SUCCESS);

		assertThat(json.fingerprint(event)).isEqualTo(EXPECTED_V1_FINGERPRINT);
	}

	@Test
	@DisplayName("같은 시각의 GMT+9와 UTC 표기는 동일 이벤트와 지문으로 처리한다")
	void normalizesEquivalentTimeOffsets() {
		WonbankTransactionSucceededEvent koreaEvent = json.read(SUCCESS);

		WonbankTransactionSucceededEvent utcEvent = json.read(SUCCESS.replace(TIME, UTC_TIME));

		assertThat(utcEvent).isEqualTo(koreaEvent);
		assertThat(json.fingerprint(utcEvent)).isEqualTo(EXPECTED_V1_FINGERPRINT);
	}

	@Test
	@DisplayName("UUID 대소문자가 달라도 동일 이벤트와 지문으로 처리한다")
	void normalizesUuidCase() {
		String upperCasePayload = SUCCESS.replace(EVENT_REF, EVENT_REF.toUpperCase(Locale.ROOT))
			.replace(TRANSACTION_REF, TRANSACTION_REF.toUpperCase(Locale.ROOT))
			.replace(SOURCE_ACCOUNT, SOURCE_ACCOUNT.toUpperCase(Locale.ROOT))
			.replace(DESTINATION_ACCOUNT, DESTINATION_ACCOUNT.toUpperCase(Locale.ROOT));

		WonbankTransactionSucceededEvent event = json.read(upperCasePayload);

		assertThat(event).isEqualTo(json.read(SUCCESS));
		assertThat(json.fingerprint(event)).isEqualTo(EXPECTED_V1_FINGERPRINT);
	}

	@Test
	@DisplayName("JSON 필드 순서와 공백이 달라도 지문은 동일하다")
	void ignoresJsonFieldOrderAndWhitespace() {
		String reordered = SUCCESS.replace("\"schemaVersion\": 1,\n  \"eventRef\": \"" + EVENT_REF + "\"",
			"\"eventRef\": \"" + EVENT_REF + "\",\n  \"schemaVersion\": 1");

		assertThat(reordered).isNotEqualTo(SUCCESS);

		String compact = reordered.replace("\n", "").replace("  ", "");

		assertThat(json.fingerprint(json.read(compact))).isEqualTo(EXPECTED_V1_FINGERPRINT);
	}

	@Test
	@DisplayName("검증된 이벤트를 저장 JSON으로 변환한 뒤 다시 읽어도 동일하다")
	void roundTripsStoredPayload() {
		WonbankTransactionSucceededEvent original = json.read(SUCCESS);

		String storedPayload = json.encode(original);

		WonbankTransactionSucceededEvent restored = json.read(storedPayload);

		assertThat(restored).isEqualTo(original);
		assertThat(json.fingerprint(restored)).isEqualTo(EXPECTED_V1_FINGERPRINT);
	}

	@Test
	@DisplayName("1원 인증 입금 이벤트도 읽되 급여 근로배정 ID로 사용하지 않는다")
	void readsOneWonEvent() {
		String payload = SUCCESS.replace("\"SALARY\"", "\"ONE_WON_VERIFICATION\"")
			.replace("\"salary:31\"", "\"" + VERIFICATION_REF + "\"")
			.replace("\"amount\": 120000", "\"amount\": 1");

		WonbankTransactionSucceededEvent event = json.read(payload);

		assertThat(event.transactionType()).isEqualTo("ONE_WON_VERIFICATION");
		assertThat(event.businessReference()).isEqualTo(VERIFICATION_REF);
		assertThat(event.amount()).isEqualTo(1L);

		assertThatThrownBy(event::workAssignmentId).isInstanceOf(IllegalStateException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"AMOUNT", "ACCOUNT", "REFERENCE"})
	@DisplayName("금액·계좌·업무 참조값이 바뀌면 이벤트 지문도 달라진다")
	void detectsChangedEventContent(String changed) {
		String payload = switch (changed) {
			case "AMOUNT" -> SUCCESS.replace("\"amount\": 120000", "\"amount\": 120001");
			case "ACCOUNT" -> SUCCESS.replace(SOURCE_ACCOUNT, VERIFICATION_REF);
			case "REFERENCE" -> SUCCESS.replace("\"salary:31\"", "\"salary:32\"");
			default -> throw new IllegalArgumentException();
		};

		assertThat(json.fingerprint(json.read(payload))).isNotEqualTo(EXPECTED_V1_FINGERPRINT);
	}

	@ParameterizedTest
	@MethodSource("invalidPayloads")
	@DisplayName("잘못된 이벤트·금액·시각·JSON 형식은 400으로 거절한다")
	void rejectsInvalidPayload(String payload) {
		assertThatThrownBy(() -> json.read(payload)).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(400));
	}

	private static Stream<String> invalidPayloads() {
		return Stream.of(null, "", "{}", "[]", "null", "{", SUCCESS + "{}", SUCCESS + " ".repeat(65_537),
			SUCCESS.replace("\"schemaVersion\": 1", "\"schemaVersion\": 1, \"schemaVersion\": 1"),
			SUCCESS.replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"),
			SUCCESS.replace("\"FARM\"", "\"INSURANCE\""),
			SUCCESS.replace("\"TRANSACTION_SUCCEEDED\"", "\"TRANSACTION_FAILED\""),
			SUCCESS.replace("\"SALARY\"", "\"PREMIUM\""), SUCCESS.replace("\"SUCCEEDED\"", "\"FAILED\""),
			SUCCESS.replace("\"KRW\"", "\"USD\""), SUCCESS.replace("\"amount\": 120000", "\"amount\": 0"),
			SUCCESS.replace("\"amount\": 120000", "\"amount\": -1"),
			SUCCESS.replace("\"amount\": 120000", "\"amount\": 1.5"),
			SUCCESS.replace("\"amount\": 120000", "\"amount\": \"120000\""),
			SUCCESS.replace("\"amount\": 120000", "\"amount\": null"),
			SUCCESS.replace("\"amount\": 120000", "\"amount\": 9223372036854775808"),
			SUCCESS.replace(EVENT_REF, "invalid-uuid"), SUCCESS.replace(SOURCE_ACCOUNT, DESTINATION_ACCOUNT),
			SUCCESS.replace("\"salary:31\"", "\"salary:0\""), SUCCESS.replace("\"salary:31\"", "\"salary:12 3\""),
			SUCCESS.replace("\"salary:31\"", "\"salary:0x1f\""),
			SUCCESS.replace("\"salary:31\"", "\"salary:9223372036854775808\""),
			SUCCESS.replace("\"completedAt\": \"" + TIME + "\"",
				"\"completedAt\": \"2026-12-07T12:00:02.123456+09:00\""),
			SUCCESS.replace(TIME, "2026-12-07T12:00:01.123456789+09:00"),
			SUCCESS.replace(TIME, "9999-12-31T23:59:59-01:00"),
			SUCCESS.replace("\"SALARY\"", "\"ONE_WON_VERIFICATION\"")
				.replace("\"salary:31\"", "\"" + VERIFICATION_REF + "\""));
	}
}