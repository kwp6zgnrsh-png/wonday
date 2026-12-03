package com.wonday.wonbankapi.idempotency.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.Status;

@DisplayName("중복 요청 처리 기록")
class IdempotencyRequestTest {

	private static final String OPERATION = "ACCOUNT_VERIFY";
	private static final String REQUEST_KEY = "6f846e21-b992-4b61-a14b-63013775f683";
	private static final String FINGERPRINT = "a".repeat(64);
	private static final String RESPONSE = """
		{"result":"VERIFIED"}
		""";
	private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 12, 2, 0, 0);

	@ParameterizedTest
	@EnumSource(ClientService.class)
	@DisplayName("서비스별 요청을 처리 중 상태로 생성한다")
	void createsProcessingRequest(ClientService clientService) {
		IdempotencyRequest request = new IdempotencyRequest(clientService, OPERATION, REQUEST_KEY, FINGERPRINT,
			CREATED_AT);

		assertThat(request.getClientService()).isEqualTo(clientService);
		assertThat(request.getOperation()).isEqualTo(OPERATION);
		assertThat(request.getRequestKey()).isEqualTo(REQUEST_KEY);
		assertThat(request.getRequestFingerprint()).isEqualTo(FINGERPRINT);
		assertThat(request.getCreatedAt()).isEqualTo(CREATED_AT);
		assertThat(request.getStatus()).isEqualTo(Status.PROCESSING);
		assertThat(request.isCompleted()).isFalse();

		assertThat(request.getTransactionId()).isNull();
		assertThat(request.getResponseStatus()).isNull();
		assertThat(request.getResponsePayload()).isNull();
		assertThat(request.getCompletedAt()).isNull();
	}

	@Test
	@DisplayName("같은 요청 지문인지 구분한다")
	void comparesFingerprint() {
		IdempotencyRequest request = newRequest();

		assertThat(request.matchesFingerprint(FINGERPRINT)).isTrue();
		assertThat(request.matchesFingerprint("b".repeat(64))).isFalse();
		assertThat(request.matchesFingerprint(null)).isFalse();
	}

	@Test
	@DisplayName("응답 상태와 JSON을 저장하며 완료 상태로 전환한다")
	void completesRequest() {
		IdempotencyRequest request = newRequest();
		LocalDateTime completedAt = CREATED_AT.plusSeconds(1);

		request.complete(200, RESPONSE, completedAt);

		assertThat(request.getStatus()).isEqualTo(Status.COMPLETED);
		assertThat(request.isCompleted()).isTrue();
		assertThat(request.getResponseStatus()).isEqualTo(200);
		assertThat(request.getResponsePayload()).isEqualTo(RESPONSE);
		assertThat(request.getCompletedAt()).isEqualTo(completedAt);
	}

	@ParameterizedTest
	@ValueSource(ints = {200, 400, 409, 500, 599})
	@DisplayName("200~599 응답 결과를 완료 기록으로 저장할 수 있다")
	void acceptsResponseStatus(int responseStatus) {
		IdempotencyRequest request = newRequest();

		request.complete(responseStatus, RESPONSE, CREATED_AT);

		assertThat(request.getResponseStatus()).isEqualTo(responseStatus);
		assertThat(request.isCompleted()).isTrue();
	}

	@Test
	@DisplayName("완료된 요청의 기존 결과를 덮어쓸 수 없다")
	void rejectsRepeatedCompletion() {
		IdempotencyRequest request = newRequest();
		request.complete(200, RESPONSE, CREATED_AT);

		assertThatThrownBy(() -> request.complete(409, "{}", CREATED_AT.plusSeconds(1))).isInstanceOf(
			IllegalStateException.class);

		assertThat(request.getResponseStatus()).isEqualTo(200);
		assertThat(request.getResponsePayload()).isEqualTo(RESPONSE);
		assertThat(request.getCompletedAt()).isEqualTo(CREATED_AT);
	}

	@ParameterizedTest
	@ValueSource(ints = {199, 600})
	@DisplayName("범위를 벗어난 응답 상태는 저장하지 않는다")
	void rejectsInvalidResponseStatus(int responseStatus) {
		IdempotencyRequest request = newRequest();

		assertThatThrownBy(() -> request.complete(responseStatus, RESPONSE, CREATED_AT)).isInstanceOf(
			IllegalArgumentException.class);

		assertProcessing(request);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "\n"})
	@DisplayName("응답 JSON이 없으면 완료할 수 없다")
	void rejectsMissingResponse(String responsePayload) {
		IdempotencyRequest request = newRequest();

		assertThatThrownBy(() -> request.complete(200, responsePayload, CREATED_AT)).isInstanceOf(
			IllegalArgumentException.class);

		assertProcessing(request);
	}

	@Test
	@DisplayName("요청 시각보다 이른 시각으로 완료할 수 없다")
	void rejectsEarlierCompletion() {
		IdempotencyRequest request = newRequest();

		assertThatThrownBy(() -> request.complete(200, RESPONSE, CREATED_AT.minusNanos(1))).isInstanceOf(
			IllegalArgumentException.class);

		assertProcessing(request);
	}

	@Test
	@DisplayName("완료 시각이 없으면 완료할 수 없다")
	void rejectsMissingCompletionTime() {
		IdempotencyRequest request = newRequest();

		assertThatThrownBy(() -> request.complete(200, RESPONSE, null)).isInstanceOf(NullPointerException.class);

		assertProcessing(request);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "ACCOUNT VERIFY", "계좌확인"})
	@DisplayName("작업 구분은 공백 없는 ASCII 문자여야 한다")
	void rejectsInvalidOperation(String operation) {
		assertThatThrownBy(() -> new IdempotencyRequest(ClientService.FARM, operation, REQUEST_KEY, FINGERPRINT,
			CREATED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "request key", "요청키"})
	@DisplayName("요청 키는 공백 없는 ASCII 문자여야 한다")
	void rejectsInvalidRequestKey(String requestKey) {
		assertThatThrownBy(() -> new IdempotencyRequest(ClientService.FARM, OPERATION, requestKey, FINGERPRINT,
			CREATED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("작업 구분 64자와 요청 키 100자를 허용한다")
	void acceptsMaximumLengths() {
		IdempotencyRequest request = new IdempotencyRequest(ClientService.FARM, "A".repeat(64), "k".repeat(100),
			FINGERPRINT, CREATED_AT);

		assertThat(request.getOperation()).hasSize(64);
		assertThat(request.getRequestKey()).hasSize(100);
	}

	@Test
	@DisplayName("작업 구분과 요청 키의 최대 길이 초과를 거부한다")
	void rejectsExcessiveLengths() {
		assertThatThrownBy(() -> new IdempotencyRequest(ClientService.FARM, "A".repeat(65), REQUEST_KEY, FINGERPRINT,
			CREATED_AT)).isInstanceOf(IllegalArgumentException.class);

		assertThatThrownBy(() -> new IdempotencyRequest(ClientService.FARM, OPERATION, "k".repeat(101), FINGERPRINT,
			CREATED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"abc", "A", " "})
	@DisplayName("잘못된 요청 지문을 거부한다")
	void rejectsInvalidFingerprint(String fingerprint) {
		assertThatThrownBy(() -> new IdempotencyRequest(ClientService.FARM, OPERATION, REQUEST_KEY, fingerprint,
			CREATED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("요청 지문은 정확히 소문자 16진수 64자리여야 한다")
	void rejectsWrongFingerprintFormat() {
		for (String fingerprint : new String[] {"a".repeat(63), "a".repeat(65), "A".repeat(64), "g".repeat(64)}) {
			assertThatThrownBy(() -> new IdempotencyRequest(ClientService.FARM, OPERATION, REQUEST_KEY, fingerprint,
				CREATED_AT)).isInstanceOf(IllegalArgumentException.class);
		}
	}

	@Test
	@DisplayName("요청 서비스가 없으면 생성할 수 없다")
	void rejectsMissingClientService() {
		assertThatThrownBy(
			() -> new IdempotencyRequest(null, OPERATION, REQUEST_KEY, FINGERPRINT, CREATED_AT)).isInstanceOf(
			NullPointerException.class);
	}

	@Test
	@DisplayName("요청 시각이 없으면 생성할 수 없다")
	void rejectsMissingCreationTime() {
		assertThatThrownBy(
			() -> new IdempotencyRequest(ClientService.FARM, OPERATION, REQUEST_KEY, FINGERPRINT, null)).isInstanceOf(
			NullPointerException.class);
	}

	private IdempotencyRequest newRequest() {
		return new IdempotencyRequest(ClientService.FARM, OPERATION, REQUEST_KEY, FINGERPRINT, CREATED_AT);
	}

	private void assertProcessing(IdempotencyRequest request) {
		assertThat(request.getStatus()).isEqualTo(Status.PROCESSING);
		assertThat(request.getResponseStatus()).isNull();
		assertThat(request.getResponsePayload()).isNull();
		assertThat(request.getCompletedAt()).isNull();
	}
}