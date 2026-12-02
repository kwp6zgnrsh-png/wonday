package com.wonday.wonbankapi.accountverification.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.wonbankapi.accountverification.dto.AccountVerificationRequest;
import com.wonday.wonbankapi.accountverification.dto.AccountVerificationResponse;
import com.wonday.wonbankapi.accountverification.entity.AccountVerification.Result;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;

import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("계좌 확인 요청 처리 서비스")
class AccountVerificationServiceTest {

	private static final String REQUEST_KEY = "6f846e21-b992-4b61-a14b-63013775f683";
	private static final String FINGERPRINT = "a".repeat(64);
	private static final String GRANT_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
	private static final String ACCOUNT_REF = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
	private static final String VERIFICATION_REF = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
	private static final Long REQUEST_ID = 10L;

	@Mock
	private AccountVerificationFingerprint fingerprintCalculator;

	@Mock
	private IdempotencyService idempotencyService;

	@Mock
	private AccountVerificationProcessor processor;

	@Mock
	private ObjectMapper objectMapper;

	private AccountVerificationService service;

	@BeforeEach
	void setUp() {
		service = new AccountVerificationService(fingerprintCalculator, idempotencyService, processor, objectMapper);
	}

	@ParameterizedTest
	@EnumSource(ServiceCode.class)
	@DisplayName("호출 서비스를 변환하여 중복 처리와 계좌 검증에 전달한다")
	void delegatesWithAuthenticatedService(ServiceCode serviceCode) {
		ClientService clientService = ClientService.valueOf(serviceCode.name());

		AccountVerificationRequest request = request();
		AccountVerificationResponse response = response(Result.VERIFIED);
		String json = "{\"result\":\"VERIFIED\"}";

		when(fingerprintCalculator.calculate(clientService, request)).thenReturn(FINGERPRINT);
		stubExecution(clientService);
		when(processor.verify(REQUEST_ID, serviceCode, request)).thenReturn(response);
		when(objectMapper.writeValueAsString(response)).thenReturn(json);

		IdempotencyResponse result = service.verify(serviceCode, REQUEST_KEY, request);

		assertThat(result).isEqualTo(new IdempotencyResponse(200, json));

		verify(idempotencyService).execute(eq(clientService), eq(AccountVerificationFingerprint.OPERATION),
			eq(REQUEST_KEY), eq(FINGERPRINT), any());

		verify(processor).verify(REQUEST_ID, serviceCode, request);
	}

	@Test
	@DisplayName("UUID는 소문자로 정규화하고 외부 회원 ID는 그대로 전달한다")
	void normalizesReferencesWithoutChangingExternalMemberId() {
		AccountVerificationRequest original = new AccountVerificationRequest("MemberA",
			GRANT_REF.toUpperCase(Locale.ROOT), ACCOUNT_REF.toUpperCase(Locale.ROOT));

		AccountVerificationRequest normalized = new AccountVerificationRequest("MemberA", GRANT_REF, ACCOUNT_REF);

		AccountVerificationResponse response = response(Result.VERIFIED);

		when(fingerprintCalculator.calculate(ClientService.FARM, original)).thenReturn(FINGERPRINT);
		stubExecution(ClientService.FARM);
		when(processor.verify(REQUEST_ID, ServiceCode.FARM, normalized)).thenReturn(response);
		when(objectMapper.writeValueAsString(response)).thenReturn("{\"result\":\"VERIFIED\"}");

		service.verify(ServiceCode.FARM, REQUEST_KEY, original);

		verify(processor).verify(REQUEST_ID, ServiceCode.FARM, normalized);
	}

	@ParameterizedTest(name = "{0} → HTTP {1}")
	@MethodSource("responseStatuses")
	@DisplayName("검증 결과에 맞는 HTTP 상태와 JSON을 반환한다")
	void mapsResultToHttpStatus(Result verificationResult, int statusCode) {
		AccountVerificationRequest request = request();
		AccountVerificationResponse response = response(verificationResult);

		String json = "{\"result\":\"" + verificationResult.name() + "\"}";

		when(fingerprintCalculator.calculate(ClientService.FARM, request)).thenReturn(FINGERPRINT);
		stubExecution(ClientService.FARM);
		when(processor.verify(REQUEST_ID, ServiceCode.FARM, request)).thenReturn(response);
		when(objectMapper.writeValueAsString(response)).thenReturn(json);

		IdempotencyResponse result = service.verify(ServiceCode.FARM, REQUEST_KEY, request);

		assertThat(result.statusCode()).isEqualTo(statusCode);
		assertThat(result.responsePayload()).isEqualTo(json);
	}

	static Stream<Arguments> responseStatuses() {
		return Stream.of(Arguments.of(Result.VERIFIED, 200), Arguments.of(Result.NOT_FOUND, 403),
			Arguments.of(Result.OWNER_MISMATCH, 403), Arguments.of(Result.INACTIVE, 409),
			Arguments.of(Result.NOT_AUTHORIZED, 403), Arguments.of(Result.UNAVAILABLE, 503));
	}

	@Test
	@DisplayName("중복 처리 서비스가 기존 결과를 반환하면 재검증하지 않는다")
	void returnsCachedResponseWithoutProcessing() {
		AccountVerificationRequest request = request();
		IdempotencyResponse cached = new IdempotencyResponse(200, "{\"result\":\"VERIFIED\"}");

		when(fingerprintCalculator.calculate(ClientService.FARM, request)).thenReturn(FINGERPRINT);

		when(idempotencyService.execute(eq(ClientService.FARM), eq(AccountVerificationFingerprint.OPERATION),
			eq(REQUEST_KEY), eq(FINGERPRINT), any())).thenReturn(cached);

		IdempotencyResponse result = service.verify(ServiceCode.FARM, REQUEST_KEY, request);

		assertThat(result).isSameAs(cached);
		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("요청 형식 검증에 실패하면 중복 처리와 계좌 검증을 시작하지 않는다")
	void stopsWhenFingerprintValidationFails() {
		AccountVerificationRequest request = request();
		IllegalArgumentException failure = new IllegalArgumentException("잘못된 요청");

		when(fingerprintCalculator.calculate(ClientService.FARM, request)).thenThrow(failure);

		assertThatThrownBy(() -> service.verify(ServiceCode.FARM, REQUEST_KEY, request)).isSameAs(failure);

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("계좌 검증 중 예외가 발생하면 그대로 전달한다")
	void propagatesProcessorFailure() {
		AccountVerificationRequest request = request();
		IllegalStateException failure = new IllegalStateException("테스트 검증 실패");

		when(fingerprintCalculator.calculate(ClientService.FARM, request)).thenReturn(FINGERPRINT);
		stubExecution(ClientService.FARM);
		when(processor.verify(REQUEST_ID, ServiceCode.FARM, request)).thenThrow(failure);

		assertThatThrownBy(() -> service.verify(ServiceCode.FARM, REQUEST_KEY, request)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("응답 직렬화에 실패하면 예외를 전달한다")
	void propagatesSerializationFailure() {
		AccountVerificationRequest request = request();
		AccountVerificationResponse response = response(Result.VERIFIED);
		IllegalStateException failure = new IllegalStateException("테스트 직렬화 실패");

		when(fingerprintCalculator.calculate(ClientService.FARM, request)).thenReturn(FINGERPRINT);
		stubExecution(ClientService.FARM);
		when(processor.verify(REQUEST_ID, ServiceCode.FARM, request)).thenReturn(response);
		when(objectMapper.writeValueAsString(response)).thenThrow(failure);

		assertThatThrownBy(() -> service.verify(ServiceCode.FARM, REQUEST_KEY, request)).isSameAs(failure);
	}

	@Test
	@DisplayName("호출 서비스가 없으면 처리하지 않는다")
	void rejectsMissingService() {
		assertThatThrownBy(() -> service.verify(null, REQUEST_KEY, request())).isInstanceOf(NullPointerException.class);

		verifyNoInteractions(fingerprintCalculator, idempotencyService, processor, objectMapper);
	}

	private void stubExecution(ClientService clientService) {
		when(
			idempotencyService.execute(eq(clientService), eq(AccountVerificationFingerprint.OPERATION), eq(REQUEST_KEY),
				eq(FINGERPRINT), any())).thenAnswer(invocation -> {
			Function<Long, IdempotencyResponse> action = invocation.getArgument(4);

			return action.apply(REQUEST_ID);
		});
	}

	private AccountVerificationRequest request() {
		return new AccountVerificationRequest("42", GRANT_REF, ACCOUNT_REF);
	}

	private AccountVerificationResponse response(Result result) {
		boolean verified = result == Result.VERIFIED;

		return new AccountVerificationResponse(VERIFICATION_REF, result, verified ? ACCOUNT_REF : null,
			verified ? "020" : null, verified ? null : "TEST_FAILURE",
			OffsetDateTime.parse("2026-12-02T09:00:00+09:00"));
	}
}