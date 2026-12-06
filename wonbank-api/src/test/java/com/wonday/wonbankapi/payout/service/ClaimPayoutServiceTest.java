package com.wonday.wonbankapi.payout.service;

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
import com.wonday.wonbankapi.payout.dto.ClaimPayoutRequest;
import com.wonday.wonbankapi.payout.dto.ClaimPayoutResponse;

import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("보험금 지급 멱등성 서비스 단위 테스트")
class ClaimPayoutServiceTest {

	private static final String GRANT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String INSURER_ACCOUNT_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final String BUSINESS_REFERENCE = "claim-payout:456";

	// Python hashlib와 길이 접두사 인코딩으로 독립 계산한 고정값.
	private static final String FINGERPRINT_V1 = "624048551b67f2a7ee57d803cf5dcaad5579d621ce2dcdd7ac24a047f553413c";

	private static final String FINGERPRINT_V2 = "f489000b7061e4c52f1b7df4e59e5f66c892e43aef9027ebfd170b0ea98d3f9c";

	private static final String FINGERPRINT_V3 = "b325e1172afdaa3ab78e1cda95a731e8975919585d00ef3ff987941e81dac4e3";

	private static final String FINGERPRINT_V3_ATTEMPT_2 = "e9941a4c5e6b3d6d97adbd27353e63352c76757d70bd28da85bf58acbeb97be9";

	private static final ClaimPayoutRequest REQUEST = new ClaimPayoutRequest(456L, "42", GRANT_REF, 100_000L);

	private static final String STORED_PAYLOAD = """
		{
		  "payoutId": 456,
		  "transactionRef": "33333333-4444-4555-8666-777777777777",
		  "insurerAccountRef": "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff",
		  "destinationAccountRef": "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa",
		  "amount": 100000,
		  "currency": "KRW",
		  "completedAt": "2026-12-03T09:00:00+09:00"
		}
		""";

	private static final IdempotencyResponse STORED_RESPONSE = new IdempotencyResponse(200, STORED_PAYLOAD);

	@Mock
	private IdempotencyService idempotencyService;

	@Mock
	private ClaimPayoutProcessor processor;

	@Mock
	private ObjectMapper objectMapper;

	@Captor
	private ArgumentCaptor<BiPredicate<String, String>> legacyMatcherCaptor;

	private ClaimPayoutService service;

	@BeforeEach
	void setUp() {
		service = new ClaimPayoutService(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("지급 건의 업무 참조값 및 고정된 v3 지문을 전달한다")
	void delegatesWithV3Fingerprint() {
		returnStoredResponse();

		IdempotencyResponse result = service.pay(ServiceCode.INSURANCE, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);

		verify(idempotencyService).execute(eq(ClientService.INSURANCE), eq("CLAIM_PAYOUT"), eq(BUSINESS_REFERENCE),
			eq(FINGERPRINT_V3), any(), any());
	}

	@Test
	@DisplayName("최초 시도는 기존 v2 지문과 호환되며 응답 본문을 해석하지 않는다")
	void acceptsPreviousV2Fingerprint() {
		BiPredicate<String, String> matcher = captureLegacyMatcher(REQUEST);

		assertThat(matcher.test(FINGERPRINT_V2, STORED_PAYLOAD)).isTrue();

		verifyNoInteractions(objectMapper, processor);
	}

	@Test
	@DisplayName("두 번째 시도는 기존 v1·v2 지문과 호환하지 않는다")
	void rejectsLegacyFingerprintsForLaterAttempt() {
		ClaimPayoutRequest request = new ClaimPayoutRequest(456L, "42", GRANT_REF, 100_000L, 2L);

		BiPredicate<String, String> matcher = captureLegacyMatcher(request);

		assertThat(matcher.test(FINGERPRINT_V1, STORED_PAYLOAD)).isFalse();

		assertThat(matcher.test(FINGERPRINT_V2, STORED_PAYLOAD)).isFalse();

		verifyNoInteractions(objectMapper, processor);
	}

	@Test
	@DisplayName("같은 지급 건도 시도 번호가 다르면 지문이 달라진다")
	void separatesAttemptFingerprints() {
		returnStoredResponse();

		service.pay(ServiceCode.INSURANCE, REQUEST);

		service.pay(ServiceCode.INSURANCE, new ClaimPayoutRequest(456L, "42", GRANT_REF, 100_000L, 2L));

		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(2)).execute(eq(ClientService.INSURANCE), eq("CLAIM_PAYOUT"),
			eq(BUSINESS_REFERENCE), fingerprints.capture(), any(), any());

		assertThat(fingerprints.getAllValues()).containsExactly(FINGERPRINT_V3, FINGERPRINT_V3_ATTEMPT_2);
	}

	@Test
	@DisplayName("완료 응답 재조회에서는 실제 지급과 직렬화를 다시 실행하지 않는다")
	void replayDoesNotExecutePayout() {
		returnStoredResponse();

		IdempotencyResponse result = service.pay(ServiceCode.INSURANCE, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);
		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("저장된 당시 공용 계좌로 기존 v1 지문의 호환성을 확인한다")
	void acceptsLegacyFingerprint() {
		BiPredicate<String, String> matcher = captureLegacyMatcher(REQUEST);

		when(objectMapper.readValue(STORED_PAYLOAD, ClaimPayoutResponse.class)).thenReturn(response());

		assertThat(matcher.test(FINGERPRINT_V1, STORED_PAYLOAD)).isTrue();

		verifyNoInteractions(processor);
	}

	@ParameterizedTest
	@MethodSource("changedRequests")
	@DisplayName("요청 내용이 달라지면 기존 v1 지문과 일치하지 않는다")
	void rejectsChangedRequestForLegacyFingerprint(ClaimPayoutRequest changedRequest) {
		BiPredicate<String, String> matcher = captureLegacyMatcher(changedRequest);

		when(objectMapper.readValue(STORED_PAYLOAD, ClaimPayoutResponse.class)).thenReturn(response());

		assertThat(matcher.test(FINGERPRINT_V1, STORED_PAYLOAD)).isFalse();

		verifyNoInteractions(processor);
	}

	@Test
	@DisplayName("새 요청은 멱등성 콜백 안에서 지급하고 응답을 직렬화한다")
	void executesPayoutInsideCallback() {
		ClaimPayoutResponse response = response();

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
			.withMessage("보험금 지급 요청이 필요합니다.");

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("새 거래의 공용 계좌 설정 오류는 Processor에서 전달된다")
	void propagatesMissingConfigurationForNewPayout() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
			"보험사 공용 계좌가 설정되지 않았습니다.");

		when(processor.process(ServiceCode.INSURANCE, REQUEST)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("다른 보험금 지급 건은 별도의 멱등성 요청 키를 사용한다")
	void separatesPayoutIds() {
		returnStoredResponse();

		service.pay(ServiceCode.INSURANCE, REQUEST);

		service.pay(ServiceCode.INSURANCE, new ClaimPayoutRequest(457L, "42", GRANT_REF, 100_000L));

		ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(2)).execute(eq(ClientService.INSURANCE), eq("CLAIM_PAYOUT"), keys.capture(),
			anyString(), any(), any());

		assertThat(keys.getAllValues()).containsExactly("claim-payout:456", "claim-payout:457");
	}

	@Test
	@DisplayName("회원·동의·금액이 다르면 v3 지문도 다르다")
	void changedPayoutDetailsChangeFingerprint() {
		returnStoredResponse();

		service.pay(ServiceCode.INSURANCE, REQUEST);

		service.pay(ServiceCode.INSURANCE, new ClaimPayoutRequest(456L, "43", GRANT_REF, 100_000L));

		service.pay(ServiceCode.INSURANCE,
			new ClaimPayoutRequest(456L, "42", "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", 100_000L));

		service.pay(ServiceCode.INSURANCE, new ClaimPayoutRequest(456L, "42", GRANT_REF, 200_000L));

		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(4)).execute(eq(ClientService.INSURANCE), eq("CLAIM_PAYOUT"),
			eq(BUSINESS_REFERENCE), fingerprints.capture(), any(), any());

		assertThat(fingerprints.getAllValues()).hasSize(4).doesNotHaveDuplicates();

		assertThat(fingerprints.getAllValues().getFirst()).isEqualTo(FINGERPRINT_V3);
	}

	@Test
	@DisplayName("동의 UUID의 대소문자 차이는 동일한 v3 지문으로 처리한다")
	void normalizesGrantReference() {
		returnStoredResponse();

		ClaimPayoutRequest uppercaseRequest = new ClaimPayoutRequest(456L, "42", "AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE",
			100_000L);

		service.pay(ServiceCode.INSURANCE, REQUEST);
		service.pay(ServiceCode.INSURANCE, uppercaseRequest);

		verify(idempotencyService, times(2)).execute(eq(ClientService.INSURANCE), eq("CLAIM_PAYOUT"),
			eq(BUSINESS_REFERENCE), eq(FINGERPRINT_V3), any(), any());
	}

	@Test
	@DisplayName("지급 처리 실패를 정상 응답으로 바꾸지 않는다")
	void propagatesProcessorFailure() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.CONFLICT, "테스트용 지급 실패");

		when(processor.process(ServiceCode.INSURANCE, REQUEST)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("응답 직렬화 실패를 트랜잭션 호출부로 전달한다")
	void propagatesSerializationFailure() {
		ClaimPayoutResponse response = response();

		IllegalStateException failure = new IllegalStateException("테스트용 직렬화 실패");

		when(processor.process(ServiceCode.INSURANCE, REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);
	}

	private BiPredicate<String, String> captureLegacyMatcher(ClaimPayoutRequest request) {
		returnStoredResponse();

		service.pay(ServiceCode.INSURANCE, request);

		verify(idempotencyService).execute(eq(ClientService.INSURANCE), eq("CLAIM_PAYOUT"), anyString(), anyString(),
			legacyMatcherCaptor.capture(), any());

		return legacyMatcherCaptor.getValue();
	}

	private ClaimPayoutResponse response() {
		return new ClaimPayoutResponse(456L, "33333333-4444-4555-8666-777777777777", INSURER_ACCOUNT_REF,
			"cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", 100_000L, "KRW", OffsetDateTime.parse("2026-12-03T09:00:00+09:00"));
	}

	private void returnStoredResponse() {
		when(
			idempotencyService.execute(eq(ClientService.INSURANCE), eq("CLAIM_PAYOUT"), anyString(), anyString(), any(),
				any())).thenReturn(STORED_RESPONSE);
	}

	private void executeCallback() {
		when(idempotencyService.execute(eq(ClientService.INSURANCE), eq("CLAIM_PAYOUT"), eq(BUSINESS_REFERENCE),
			anyString(), any(), any())).thenAnswer(invocation -> {
			Function<Long, IdempotencyResponse> action = invocation.getArgument(5);

			return action.apply(501L);
		});
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}

	private static Stream<ClaimPayoutRequest> changedRequests() {
		return Stream.of(new ClaimPayoutRequest(457L, "42", GRANT_REF, 100_000L),
			new ClaimPayoutRequest(456L, "43", GRANT_REF, 100_000L),
			new ClaimPayoutRequest(456L, "42", "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", 100_000L),
			new ClaimPayoutRequest(456L, "42", GRANT_REF, 200_000L));
	}
}