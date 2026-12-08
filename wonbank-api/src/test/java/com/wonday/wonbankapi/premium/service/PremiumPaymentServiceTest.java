package com.wonday.wonbankapi.premium.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentRequest;
import com.wonday.wonbankapi.premium.dto.PremiumPaymentResponse;

import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("보험료 수납 멱등성 서비스 단위 테스트")
class PremiumPaymentServiceTest {

	private static final String GRANT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String INSURER_ACCOUNT_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final String BUSINESS_REFERENCE = "premium:123:1";

	// Python hashlib와 길이 접두사 인코딩으로 독립 계산한 고정값.
	private static final String FINGERPRINT_V1 = "ac796a4880cca6b24e1da82fac26d6665b199fafdbd48cddd3e6ce2a928c2229";

	private static final String FINGERPRINT_V2 = "923dd2230e22d0d464ffce200755a8b6484795e8c9f823ece3d61719fd65b211";

	private static final String FINGERPRINT_V3_ATTEMPT_1 = "f7bc5f4cb4c9a37257f14d393f57490f908b6e39fc6ef3aae2dbe421b504d2ec";

	private static final String FINGERPRINT_V3_ATTEMPT_2 = "f55db3978c850e5e4099a214b75befa4442012ea44b133e0af0c089fe905040f";

	private static final PremiumPaymentRequest REQUEST = new PremiumPaymentRequest(123L, 1L, "42", GRANT_REF, 10_000L);

	private static final String STORED_PAYLOAD = """
		{
		  "contractId": 123,
		  "installmentNumber": 1,
		  "transactionRef": "33333333-4444-4555-8666-777777777777",
		  "sourceAccountRef": "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa",
		  "insurerAccountRef": "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff",
		  "amount": 10000,
		  "currency": "KRW",
		  "completedAt": "2026-12-03T09:00:00+09:00"
		}
		""";

	private static final IdempotencyResponse STORED_RESPONSE = new IdempotencyResponse(200, STORED_PAYLOAD);

	@Mock
	private IdempotencyService idempotencyService;

	@Mock
	private PremiumPaymentProcessor processor;

	@Mock
	private ObjectMapper objectMapper;

	@Captor
	private ArgumentCaptor<BiPredicate<String, String>> legacyMatcherCaptor;

	private PremiumPaymentService service;

	@BeforeEach
	void setUp() {
		service = new PremiumPaymentService(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("최초 시도의 업무 키와 고정된 v3 지문을 전달한다")
	void delegatesWithFixedV3Fingerprint() {
		returnStoredResponse();

		assertThat(service.pay(ServiceCode.INSURANCE, REQUEST)).isSameAs(STORED_RESPONSE);

		verify(idempotencyService).execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"), eq(BUSINESS_REFERENCE),
			eq(FINGERPRINT_V3_ATTEMPT_1), any(), any());
	}

	@Test
	@DisplayName("두 번째 시도는 같은 업무 키와 별도의 고정된 v3 지문을 사용한다")
	void includesAttemptNumberInFingerprint() {
		returnStoredResponse();

		service.pay(ServiceCode.INSURANCE, REQUEST);
		service.pay(ServiceCode.INSURANCE, secondAttempt());

		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(2)).execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"),
			eq(BUSINESS_REFERENCE), fingerprints.capture(), any(), any());

		assertThat(fingerprints.getAllValues()).containsExactly(FINGERPRINT_V3_ATTEMPT_1, FINGERPRINT_V3_ATTEMPT_2);
	}

	@Test
	@DisplayName("완료 응답 재조회에서는 수납 처리와 직렬화를 다시 실행하지 않는다")
	void replayDoesNotExecutePayment() {
		returnStoredResponse();

		assertThat(service.pay(ServiceCode.INSURANCE, REQUEST)).isSameAs(STORED_RESPONSE);

		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("최초 시도는 기존 v2 지문과 호환되며 응답을 다시 파싱하지 않는다")
	void acceptsV2FingerprintForFirstAttempt() {
		BiPredicate<String, String> matcher = captureLegacyMatcher(REQUEST);

		assertThat(matcher.test(FINGERPRINT_V2, STORED_PAYLOAD)).isTrue();

		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("최초 시도는 저장 당시 공용 계좌를 사용하여 기존 v1 지문과 호환된다")
	void acceptsV1FingerprintForFirstAttempt() {
		BiPredicate<String, String> matcher = captureLegacyMatcher(REQUEST);

		when(objectMapper.readValue(STORED_PAYLOAD, PremiumPaymentResponse.class)).thenReturn(response());

		assertThat(matcher.test(FINGERPRINT_V1, STORED_PAYLOAD)).isTrue();

		verifyNoInteractions(processor);
	}

	@ParameterizedTest
	@ValueSource(strings = {FINGERPRINT_V1, FINGERPRINT_V2})
	@DisplayName("두 번째 시도는 기존 v1 또는 v2 기록과 호환 처리하지 않는다")
	void rejectsLegacyFingerprintForSecondAttempt(String fingerprint) {
		BiPredicate<String, String> matcher = captureLegacyMatcher(secondAttempt());

		assertThat(matcher.test(fingerprint, STORED_PAYLOAD)).isFalse();

		verifyNoInteractions(processor, objectMapper);
	}

	@ParameterizedTest
	@MethodSource("changedRequests")
	@DisplayName("요청 내용이 달라지면 기존 v1 지문과 일치하지 않는다")
	void rejectsChangedRequestForV1(PremiumPaymentRequest changedRequest) {
		BiPredicate<String, String> matcher = captureLegacyMatcher(changedRequest);

		when(objectMapper.readValue(STORED_PAYLOAD, PremiumPaymentResponse.class)).thenReturn(response());

		assertThat(matcher.test(FINGERPRINT_V1, STORED_PAYLOAD)).isFalse();

		verifyNoInteractions(processor);
	}

	@ParameterizedTest
	@MethodSource("changedRequests")
	@DisplayName("요청 내용이 달라지면 기존 v2 지문과 일치하지 않는다")
	void rejectsChangedRequestForV2(PremiumPaymentRequest changedRequest) {
		BiPredicate<String, String> matcher = captureLegacyMatcher(changedRequest);

		// v2가 일치하지 않으면 v1 호환성 확인도 수행한다.
		when(objectMapper.readValue(STORED_PAYLOAD, PremiumPaymentResponse.class)).thenReturn(response());

		assertThat(matcher.test(FINGERPRINT_V2, STORED_PAYLOAD)).isFalse();

		verifyNoInteractions(processor);
	}

	@Test
	@DisplayName("새 요청은 멱등성 콜백 안에서 수납하고 응답을 직렬화한다")
	void executesPaymentInsideCallback() {
		PremiumPaymentResponse response = response();

		when(processor.process(ServiceCode.INSURANCE, REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenReturn(STORED_PAYLOAD);

		executeCallback();

		IdempotencyResponse result = service.pay(ServiceCode.INSURANCE, REQUEST);

		assertThat(result.statusCode()).isEqualTo(200);
		assertThat(result.responsePayload()).isEqualTo(STORED_PAYLOAD);

		verify(processor).process(ServiceCode.INSURANCE, REQUEST);
		verify(objectMapper).writeValueAsString(response);
	}

	@ParameterizedTest
	@EnumSource(value = ServiceCode.class, names = "FARM")
	@NullSource
	@DisplayName("보험 이외의 호출자는 멱등성 조회 전에 거절한다")
	void rejectsNonInsuranceService(ServiceCode serviceCode) {
		assertHttpStatus(() -> service.pay(serviceCode, REQUEST), 403);

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("요청이 없으면 멱등성 처리를 시작하지 않는다")
	void rejectsNullRequest() {
		assertThatNullPointerException().isThrownBy(() -> service.pay(ServiceCode.INSURANCE, null))
			.withMessage("보험료 수납 요청이 필요합니다.");

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("새 거래의 공용 계좌 설정 오류는 호출부로 전달한다")
	void propagatesMissingConfigurationForNewPayment() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
			"보험사 공용 계좌가 설정되지 않았습니다.");

		when(processor.process(ServiceCode.INSURANCE, REQUEST)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("계약이나 회차가 다르면 별도의 업무 키를 사용한다")
	void separatesContractsAndInstallments() {
		returnStoredResponse();

		service.pay(ServiceCode.INSURANCE, REQUEST);

		service.pay(ServiceCode.INSURANCE, new PremiumPaymentRequest(123L, 2L, "42", GRANT_REF, 10_000L));

		service.pay(ServiceCode.INSURANCE, new PremiumPaymentRequest(124L, 1L, "42", GRANT_REF, 10_000L));

		ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(3)).execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"), keys.capture(),
			anyString(), any(), any());

		assertThat(keys.getAllValues()).containsExactly("premium:123:1", "premium:123:2", "premium:124:1");
	}

	@Test
	@DisplayName("회원과 동의 및 금액이 다르면 v3 지문도 다르다")
	void changedPaymentDetailsChangeFingerprint() {
		returnStoredResponse();

		service.pay(ServiceCode.INSURANCE, REQUEST);

		service.pay(ServiceCode.INSURANCE, new PremiumPaymentRequest(123L, 1L, "43", GRANT_REF, 10_000L));

		service.pay(ServiceCode.INSURANCE,
			new PremiumPaymentRequest(123L, 1L, "42", "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", 10_000L));

		service.pay(ServiceCode.INSURANCE, new PremiumPaymentRequest(123L, 1L, "42", GRANT_REF, 20_000L));

		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(4)).execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"),
			eq(BUSINESS_REFERENCE), fingerprints.capture(), any(), any());

		assertThat(fingerprints.getAllValues()).hasSize(4).doesNotHaveDuplicates();

		assertThat(fingerprints.getAllValues().getFirst()).isEqualTo(FINGERPRINT_V3_ATTEMPT_1);
	}

	@Test
	@DisplayName("동의 UUID의 대소문자 차이는 동일한 v3 지문으로 처리한다")
	void normalizesGrantReference() {
		returnStoredResponse();

		PremiumPaymentRequest uppercaseRequest = new PremiumPaymentRequest(123L, 1L, "42",
			"AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE", 10_000L);

		service.pay(ServiceCode.INSURANCE, REQUEST);
		service.pay(ServiceCode.INSURANCE, uppercaseRequest);

		verify(idempotencyService, times(2)).execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"),
			eq(BUSINESS_REFERENCE), eq(FINGERPRINT_V3_ATTEMPT_1), any(), any());
	}

	@Test
	@DisplayName("수납 처리 실패를 정상 응답으로 바꾸지 않는다")
	void propagatesProcessorFailure() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.CONFLICT, "합성 수납 실패");

		when(processor.process(ServiceCode.INSURANCE, REQUEST)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("응답 직렬화 실패를 트랜잭션 호출부로 전달한다")
	void propagatesSerializationFailure() {
		PremiumPaymentResponse response = response();

		IllegalStateException failure = new IllegalStateException("합성 직렬화 실패");

		when(processor.process(ServiceCode.INSURANCE, REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);
	}

	@Test
	@DisplayName("꿀머니 사용액을 바꾸면 같은 업무 키에도 서로 다른 지문이 생성된다")
	void bindsHoneyAmountToFingerprint() {
		returnStoredResponse();
		for (long honey : new long[] {0L, 3_000L, 4_000L, 10_000L}) {
			service.pay(ServiceCode.INSURANCE,
				new PremiumPaymentRequest(123L, 1L, "42", GRANT_REF, 10_000L, 1L, honey));
		}
		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);
		verify(idempotencyService, times(4)).execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"),
			eq(BUSINESS_REFERENCE), fingerprints.capture(), any(), any());
		assertThat(fingerprints.getAllValues()).doesNotHaveDuplicates();
		assertThat(fingerprints.getAllValues().get(0)).isEqualTo(FINGERPRINT_V3_ATTEMPT_1);
		// Python hashlib로 별도 계산한 v4 지문.
		assertThat(fingerprints.getAllValues().get(1))
			.isEqualTo("346998982c24f19e509e3d32de91c57be625e22a7c0668733f54c101c0b37bec");
	}

	@ParameterizedTest
	@ValueSource(strings = {FINGERPRINT_V1, FINGERPRINT_V2, FINGERPRINT_V3_ATTEMPT_1})
	@DisplayName("꿀머니 요청은 과거 현금 납부 응답을 재사용하지 않는다")
	void neverMatchesCashLegacyForHoney(String storedFingerprint) {
		BiPredicate<String, String> matcher = captureLegacyMatcher(
			new PremiumPaymentRequest(123L, 1L, "42", GRANT_REF, 10_000L, 1L, 3_000L));
		assertThat(matcher.test(storedFingerprint, STORED_PAYLOAD)).isFalse();
		verifyNoInteractions(processor, objectMapper);
	}

	private BiPredicate<String, String> captureLegacyMatcher(PremiumPaymentRequest request) {
		returnStoredResponse();

		service.pay(ServiceCode.INSURANCE, request);

		verify(idempotencyService).execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"), anyString(), anyString(),
			legacyMatcherCaptor.capture(), any());

		return legacyMatcherCaptor.getValue();
	}

	private PremiumPaymentRequest secondAttempt() {
		return new PremiumPaymentRequest(123L, 1L, "42", GRANT_REF, 10_000L, 2L);
	}

	private PremiumPaymentResponse response() {
		return new PremiumPaymentResponse(123L, 1L, "33333333-4444-4555-8666-777777777777",
			"cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", INSURER_ACCOUNT_REF, 10_000L, "KRW",
			OffsetDateTime.parse("2026-12-03T09:00:00+09:00"));
	}

	private void returnStoredResponse() {
		when(idempotencyService.execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"), anyString(), anyString(),
			any(), any())).thenReturn(STORED_RESPONSE);
	}

	private void executeCallback() {
		when(idempotencyService.execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"), eq(BUSINESS_REFERENCE),
			anyString(), any(), any())).thenAnswer(invocation -> {
			Function<Long, IdempotencyResponse> action = invocation.getArgument(5);

			return action.apply(501L);
		});
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}

	private static Stream<PremiumPaymentRequest> changedRequests() {
		return Stream.of(new PremiumPaymentRequest(124L, 1L, "42", GRANT_REF, 10_000L),
			new PremiumPaymentRequest(123L, 2L, "42", GRANT_REF, 10_000L),
			new PremiumPaymentRequest(123L, 1L, "43", GRANT_REF, 10_000L),
			new PremiumPaymentRequest(123L, 1L, "42", "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", 10_000L),
			new PremiumPaymentRequest(123L, 1L, "42", GRANT_REF, 20_000L));
	}
}