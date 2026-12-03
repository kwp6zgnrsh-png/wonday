package com.wonday.wonbankapi.premium.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.insurer.config.InsurerAccountSettings;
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

	// Python hashlib와 길이 접두사 인코딩으로 독립 계산한 v1 지문.
	private static final String FINGERPRINT_V1 = "ac796a4880cca6b24e1da82fac26d6665b199fafdbd48cddd3e6ce2a928c2229";

	private static final PremiumPaymentRequest REQUEST = new PremiumPaymentRequest(123L, 1L, "42", GRANT_REF, 10_000L);

	private static final IdempotencyResponse STORED_RESPONSE = new IdempotencyResponse(200, "{\"stored\":true}");

	@Mock
	private IdempotencyService idempotencyService;

	@Mock
	private PremiumPaymentProcessor processor;

	@Mock
	private InsurerAccountSettings insurerSettings;

	@Mock
	private ObjectMapper objectMapper;

	private PremiumPaymentService service;

	@BeforeEach
	void setUp() {
		service = new PremiumPaymentService(idempotencyService, processor, insurerSettings, objectMapper);
	}

	@Test
	@DisplayName("보험 요청을 계약과 회차의 업무 참조값 및 v1 지문으로 전달한다")
	void delegatesWithCompatibleFingerprint() {
		configureInsurerAccount();
		returnStoredResponse();

		IdempotencyResponse result = service.pay(ServiceCode.INSURANCE, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);

		verify(idempotencyService).execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"), eq(BUSINESS_REFERENCE),
			eq(FINGERPRINT_V1), any());
	}

	@Test
	@DisplayName("완료 응답 재조회에서는 출금 처리와 직렬화를 다시 실행하지 않는다")
	void replayDoesNotExecutePayment() {
		configureInsurerAccount();
		returnStoredResponse();

		IdempotencyResponse result = service.pay(ServiceCode.INSURANCE, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);

		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("새 요청은 멱등성 콜백 안에서 수납하고 응답을 직렬화한다")
	void executesPaymentInsideCallback() {
		configureInsurerAccount();

		PremiumPaymentResponse response = response();
		String payload = "{\"contractId\":123,\"installmentNumber\":1}";

		when(processor.process(ServiceCode.INSURANCE, REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenReturn(payload);

		executeCallback();

		IdempotencyResponse result = service.pay(ServiceCode.INSURANCE, REQUEST);

		assertThat(result.statusCode()).isEqualTo(200);
		assertThat(result.responsePayload()).isEqualTo(payload);

		verify(processor).process(ServiceCode.INSURANCE, REQUEST);
		verify(objectMapper).writeValueAsString(response);
	}

	@ParameterizedTest
	@EnumSource(value = ServiceCode.class, names = {"FARM"})
	@NullSource
	@DisplayName("보험 이외의 호출자는 설정과 멱등성 조회 전에 거절한다")
	void rejectsNonInsuranceService(ServiceCode serviceCode) {
		assertHttpStatus(() -> service.pay(serviceCode, REQUEST), 403);

		verifyNoInteractions(insurerSettings, idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("공용 계좌가 설정되지 않으면 멱등성 기록을 만들지 않는다")
	void rejectsMissingInsurerConfiguration() {
		when(insurerSettings.requireOperatingAccountRef()).thenThrow(
			new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "보험사 공용 계좌가 설정되지 않았습니다."));

		assertHttpStatus(() -> service.pay(ServiceCode.INSURANCE, REQUEST), 503);

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("계약이나 회차가 다르면 별도의 멱등성 요청 키를 사용한다")
	void separatesContractsAndInstallments() {
		configureInsurerAccount();
		returnStoredResponse();

		service.pay(ServiceCode.INSURANCE, REQUEST);

		service.pay(ServiceCode.INSURANCE, new PremiumPaymentRequest(123L, 2L, "42", GRANT_REF, 10_000L));

		service.pay(ServiceCode.INSURANCE, new PremiumPaymentRequest(124L, 1L, "42", GRANT_REF, 10_000L));

		ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(3)).execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"), keys.capture(),
			anyString(), any());

		assertThat(keys.getAllValues()).containsExactly("premium:123:1", "premium:123:2", "premium:124:1");
	}

	@Test
	@DisplayName("같은 계약과 회차에서 회원·동의·금액·수납 계좌가 다르면 지문도 다르다")
	void changedPaymentDetailsChangeFingerprint() {
		configureInsurerAccount();
		returnStoredResponse();

		service.pay(ServiceCode.INSURANCE, REQUEST);

		service.pay(ServiceCode.INSURANCE, new PremiumPaymentRequest(123L, 1L, "43", GRANT_REF, 10_000L));

		service.pay(ServiceCode.INSURANCE,
			new PremiumPaymentRequest(123L, 1L, "42", "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", 10_000L));

		service.pay(ServiceCode.INSURANCE, new PremiumPaymentRequest(123L, 1L, "42", GRANT_REF, 20_000L));

		when(insurerSettings.requireOperatingAccountRef()).thenReturn("dddddddd-eeee-4fff-8aaa-bbbbbbbbbbbb");

		service.pay(ServiceCode.INSURANCE, REQUEST);

		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(5)).execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"),
			eq(BUSINESS_REFERENCE), fingerprints.capture(), any());

		List<String> values = fingerprints.getAllValues();

		assertThat(values).hasSize(5).doesNotHaveDuplicates();
		assertThat(values.getFirst()).isEqualTo(FINGERPRINT_V1);
	}

	@Test
	@DisplayName("동의 UUID의 대소문자 차이는 동일 요청 지문으로 처리한다")
	void normalizesGrantReference() {
		configureInsurerAccount();
		returnStoredResponse();

		PremiumPaymentRequest uppercaseRequest = new PremiumPaymentRequest(123L, 1L, "42",
			"AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE", 10_000L);

		service.pay(ServiceCode.INSURANCE, REQUEST);
		service.pay(ServiceCode.INSURANCE, uppercaseRequest);

		verify(idempotencyService, times(2)).execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"),
			eq(BUSINESS_REFERENCE), eq(FINGERPRINT_V1), any());
	}

	@Test
	@DisplayName("수납 처리 실패를 정상 응답으로 바꾸지 않는다")
	void propagatesProcessorFailure() {
		configureInsurerAccount();

		ResponseStatusException failure = new ResponseStatusException(HttpStatus.CONFLICT, "테스트용 수납 실패");

		when(processor.process(ServiceCode.INSURANCE, REQUEST)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("응답 직렬화 실패를 트랜잭션 호출부로 전달한다")
	void propagatesSerializationFailure() {
		configureInsurerAccount();

		PremiumPaymentResponse response = response();

		IllegalStateException failure = new IllegalStateException("테스트용 직렬화 실패");

		when(processor.process(ServiceCode.INSURANCE, REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.INSURANCE, REQUEST)).isSameAs(failure);
	}

	private PremiumPaymentResponse response() {
		return new PremiumPaymentResponse(123L, 1L, "33333333-4444-4555-8666-777777777777",
			"cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", INSURER_ACCOUNT_REF, 10_000L, "KRW",
			OffsetDateTime.parse("2026-12-03T09:00:00+09:00"));
	}

	private void configureInsurerAccount() {
		when(insurerSettings.requireOperatingAccountRef()).thenReturn(INSURER_ACCOUNT_REF);
	}

	private void returnStoredResponse() {
		when(idempotencyService.execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"), anyString(), anyString(),
			any())).thenReturn(STORED_RESPONSE);
	}

	private void executeCallback() {
		when(idempotencyService.execute(eq(ClientService.INSURANCE), eq("PREMIUM_PAYMENT"), eq(BUSINESS_REFERENCE),
			anyString(), any())).thenAnswer(invocation -> {
			Function<Long, IdempotencyResponse> action = invocation.getArgument(4);

			return action.apply(501L);
		});
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}
}