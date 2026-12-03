package com.wonday.wonbankapi.salary.service;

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
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentRequest;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResponse;

import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("급여 지급 멱등성 서비스 단위 테스트")
class SalaryPaymentServiceTest {

	private static final String EMPLOYER_GRANT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String WORKER_GRANT_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	// Python hashlib와 길이 접두사 인코딩으로 독립 계산한 v1 지문.
	private static final String FINGERPRINT_V1 = "aa79c3d71c050321e61b430d398e879ae8d3c00b1dac791bd5c247b2ed713f40";

	private static final SalaryPaymentRequest REQUEST = new SalaryPaymentRequest(789L, "101", "42", EMPLOYER_GRANT_REF,
		WORKER_GRANT_REF, 120_000L);

	private static final IdempotencyResponse STORED_RESPONSE = new IdempotencyResponse(200, "{\"stored\":true}");

	@Mock
	private IdempotencyService idempotencyService;

	@Mock
	private SalaryPaymentProcessor processor;

	@Mock
	private ObjectMapper objectMapper;

	private SalaryPaymentService service;

	@BeforeEach
	void setUp() {
		service = new SalaryPaymentService(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("근로배정 ID와 v1 지문으로 멱등성 서비스에 전달한다")
	void delegatesWithCompatibleFingerprint() {
		returnStoredResponse();

		IdempotencyResponse result = service.pay(ServiceCode.FARM, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);

		verify(idempotencyService).execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), eq("salary:789"),
			eq(FINGERPRINT_V1), any());
	}

	@Test
	@DisplayName("저장된 완료 응답을 반환할 때 실제 지급을 다시 실행하지 않는다")
	void replayDoesNotExecutePayment() {
		returnStoredResponse();

		IdempotencyResponse result = service.pay(ServiceCode.FARM, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);

		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("새 요청은 멱등성 콜백 안에서 지급하고 응답을 직렬화한다")
	void executesPaymentInsideCallback() {
		SalaryPaymentResponse response = response();
		String payload = "{\"workAssignmentId\":789}";

		when(processor.process(ServiceCode.FARM, REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenReturn(payload);

		executeCallback();

		IdempotencyResponse result = service.pay(ServiceCode.FARM, REQUEST);

		assertThat(result.statusCode()).isEqualTo(200);
		assertThat(result.responsePayload()).isEqualTo(payload);

		verify(processor).process(ServiceCode.FARM, REQUEST);
		verify(objectMapper).writeValueAsString(response);
	}

	@ParameterizedTest
	@EnumSource(value = ServiceCode.class, names = {"INSURANCE"})
	@NullSource
	@DisplayName("농업 이외의 호출자는 멱등성 조회 전에 거절한다")
	void rejectsNonFarmService(ServiceCode serviceCode) {
		assertHttpStatus(() -> service.pay(serviceCode, REQUEST), 403);

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("다른 근로배정은 별도의 지급 요청 키를 사용한다")
	void separatesWorkAssignments() {
		returnStoredResponse();

		service.pay(ServiceCode.FARM, REQUEST);

		service.pay(ServiceCode.FARM,
			new SalaryPaymentRequest(790L, "101", "42", EMPLOYER_GRANT_REF, WORKER_GRANT_REF, 120_000L));

		ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(2)).execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), keys.capture(),
			anyString(), any());

		assertThat(keys.getAllValues()).containsExactly("salary:789", "salary:790");
	}

	@Test
	@DisplayName("같은 근로배정에서 당사자·동의·금액이 달라지면 지문도 다르다")
	void changedPaymentDetailsChangeFingerprint() {
		returnStoredResponse();

		List<SalaryPaymentRequest> variations = List.of(REQUEST,

			new SalaryPaymentRequest(789L, "102", "42", EMPLOYER_GRANT_REF, WORKER_GRANT_REF, 120_000L),

			new SalaryPaymentRequest(789L, "101", "43", EMPLOYER_GRANT_REF, WORKER_GRANT_REF, 120_000L),

			new SalaryPaymentRequest(789L, "101", "42", "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", WORKER_GRANT_REF,
				120_000L),

			new SalaryPaymentRequest(789L, "101", "42", EMPLOYER_GRANT_REF, "dddddddd-eeee-4fff-8aaa-bbbbbbbbbbbb",
				120_000L),

			new SalaryPaymentRequest(789L, "101", "42", EMPLOYER_GRANT_REF, WORKER_GRANT_REF, 240_000L));

		for (SalaryPaymentRequest request : variations) {
			service.pay(ServiceCode.FARM, request);
		}

		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(6)).execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), eq("salary:789"),
			fingerprints.capture(), any());

		List<String> values = fingerprints.getAllValues();

		assertThat(values).hasSize(6).doesNotHaveDuplicates();
		assertThat(values.getFirst()).isEqualTo(FINGERPRINT_V1);
	}

	@Test
	@DisplayName("두 동의 UUID의 대소문자 차이는 동일 요청으로 처리한다")
	void normalizesGrantReferences() {
		returnStoredResponse();

		SalaryPaymentRequest uppercaseRequest = new SalaryPaymentRequest(789L, "101", "42",
			"AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE", "BBBBBBBB-CCCC-4DDD-8EEE-FFFFFFFFFFFF", 120_000L);

		service.pay(ServiceCode.FARM, REQUEST);
		service.pay(ServiceCode.FARM, uppercaseRequest);

		verify(idempotencyService, times(2)).execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), eq("salary:789"),
			eq(FINGERPRINT_V1), any());
	}

	@Test
	@DisplayName("지급 처리 실패를 정상 응답으로 바꾸지 않는다")
	void propagatesProcessorFailure() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.CONFLICT, "테스트용 급여 지급 실패");

		when(processor.process(ServiceCode.FARM, REQUEST)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.FARM, REQUEST)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("응답 직렬화 실패를 트랜잭션 호출부로 전달한다")
	void propagatesSerializationFailure() {
		SalaryPaymentResponse response = response();

		IllegalStateException failure = new IllegalStateException("테스트용 직렬화 실패");

		when(processor.process(ServiceCode.FARM, REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.FARM, REQUEST)).isSameAs(failure);
	}

	private SalaryPaymentResponse response() {
		return new SalaryPaymentResponse(789L, "33333333-4444-4555-8666-777777777777",
			"cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", "dddddddd-eeee-4fff-8aaa-bbbbbbbbbbbb", 120_000L, "KRW",
			OffsetDateTime.parse("2026-12-03T09:00:00+09:00"));
	}

	private void returnStoredResponse() {
		when(idempotencyService.execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), anyString(), anyString(),
			any())).thenReturn(STORED_RESPONSE);
	}

	private void executeCallback() {
		when(idempotencyService.execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), eq("salary:789"), anyString(),
			any())).thenAnswer(invocation -> {
			Function<Long, IdempotencyResponse> action = invocation.getArgument(4);

			return action.apply(501L);
		});
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}
}