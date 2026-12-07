package com.wonday.wonbankapi.salary.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.List;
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
import com.wonday.wonbankapi.salary.dto.SalaryPaymentRequest;
import com.wonday.wonbankapi.salary.dto.SalaryPaymentResponse;

import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("급여 지급 멱등성 서비스 단위 테스트")
class SalaryPaymentServiceTest {

	private static final String EMPLOYER_GRANT = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String WORKER_GRANT = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	// Python hashlib와 길이 접두사 인코딩으로 독립 계산한 값.
	private static final String FINGERPRINT_V1 = "aa79c3d71c050321e61b430d398e879ae8d3c00b1dac791bd5c247b2ed713f40";

	private static final String FINGERPRINT_V2_ATTEMPT_1 = "db5d886a077873207e80bf53be6aa268d7ea6dab747119410833574946d91db4";

	private static final String FINGERPRINT_V2_ATTEMPT_2 = "88785b196ee6fe75512a39abaff716736962cbba2ccab1902678664ec1bbfd80";

	private static final SalaryPaymentRequest REQUEST = new SalaryPaymentRequest(789L, "101", "42", EMPLOYER_GRANT,
		WORKER_GRANT, 120_000L);

	private static final IdempotencyResponse STORED_RESPONSE = new IdempotencyResponse(200, "{\"stored\":true}");

	@Mock
	private IdempotencyService idempotencyService;

	@Mock
	private SalaryPaymentProcessor processor;

	@Mock
	private ObjectMapper objectMapper;

	@Captor
	private ArgumentCaptor<BiPredicate<String, String>> legacyMatcher;

	private SalaryPaymentService service;

	@BeforeEach
	void setUp() {
		service = new SalaryPaymentService(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("근로배정 업무 키와 고정된 v2 지문을 멱등성 서비스에 전달한다")
	void delegatesWithV2Fingerprint() {
		returnStoredResponse();

		IdempotencyResponse result = service.pay(ServiceCode.FARM, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);

		verify(idempotencyService).execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), eq("salary:789"),
			eq(FINGERPRINT_V2_ATTEMPT_1), any(), any());
	}

	@Test
	@DisplayName("저장된 완료 응답을 반환할 때 실제 지급을 다시 실행하지 않는다")
	void replayDoesNotExecutePayment() {
		returnStoredResponse();

		assertThat(service.pay(ServiceCode.FARM, REQUEST)).isSameAs(STORED_RESPONSE);

		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("최초 시도는 기존 v1 고정 지문과 호환된다")
	void acceptsLegacyV1ForFirstAttempt() {
		BiPredicate<String, String> matcher = captureLegacyMatcher(REQUEST);

		assertThat(matcher.test(FINGERPRINT_V1, "{\"stored\":true}")).isTrue();

		assertThat(matcher.test("0".repeat(64), "{\"stored\":true}")).isFalse();

		verifyNoInteractions(processor, objectMapper);
	}

	@ParameterizedTest
	@MethodSource("changedRequests")
	@DisplayName("당사자·동의·금액·시도가 달라지면 기존 v1 기록과 호환하지 않는다")
	void rejectsChangedLegacyRequest(SalaryPaymentRequest request) {
		BiPredicate<String, String> matcher = captureLegacyMatcher(request);

		assertThat(matcher.test(FINGERPRINT_V1, "{\"stored\":true}")).isFalse();
	}

	@Test
	@DisplayName("시도 번호가 달라도 업무 키는 같고 v2 지문은 구분된다")
	void distinguishesAttemptsWithoutChangingBusinessKey() {
		returnStoredResponse();

		service.pay(ServiceCode.FARM, REQUEST);

		service.pay(ServiceCode.FARM,
			new SalaryPaymentRequest(789L, "101", "42", EMPLOYER_GRANT, WORKER_GRANT, 120_000L, 2L));

		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(2)).execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), eq("salary:789"),
			fingerprints.capture(), any(), any());

		assertThat(fingerprints.getAllValues()).containsExactly(FINGERPRINT_V2_ATTEMPT_1, FINGERPRINT_V2_ATTEMPT_2);
	}

	@Test
	@DisplayName("당사자·동의·금액·시도가 달라지면 v2 지문도 달라진다")
	void distinguishesChangedRequests() {
		returnStoredResponse();

		service.pay(ServiceCode.FARM, REQUEST);

		List<SalaryPaymentRequest> changes = changedRequests().toList();

		for (SalaryPaymentRequest request : changes) {
			service.pay(ServiceCode.FARM, request);
		}

		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(7)).execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), eq("salary:789"),
			fingerprints.capture(), any(), any());

		assertThat(fingerprints.getAllValues()).hasSize(7).doesNotHaveDuplicates();

		assertThat(fingerprints.getAllValues().getFirst()).isEqualTo(FINGERPRINT_V2_ATTEMPT_1);
	}

	@Test
	@DisplayName("동의 UUID의 대소문자 차이는 동일한 v2 지문으로 처리한다")
	void normalizesGrantReferences() {
		returnStoredResponse();

		service.pay(ServiceCode.FARM, REQUEST);

		service.pay(ServiceCode.FARM,
			new SalaryPaymentRequest(789L, "101", "42", "AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE",
				"BBBBBBBB-CCCC-4DDD-8EEE-FFFFFFFFFFFF", 120_000L));

		verify(idempotencyService, times(2)).execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), eq("salary:789"),
			eq(FINGERPRINT_V2_ATTEMPT_1), any(), any());
	}

	@Test
	@DisplayName("다른 근로배정은 다른 업무 키로 전달한다")
	void separatesAssignments() {
		returnStoredResponse();

		service.pay(ServiceCode.FARM, REQUEST);

		service.pay(ServiceCode.FARM,
			new SalaryPaymentRequest(790L, "101", "42", EMPLOYER_GRANT, WORKER_GRANT, 120_000L));

		ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(2)).execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), keys.capture(),
			anyString(), any(), any());

		assertThat(keys.getAllValues()).containsExactly("salary:789", "salary:790");
	}

	@Test
	@DisplayName("새 요청은 멱등성 트랜잭션 콜백 안에서 지급하고 직렬화한다")
	void executesPaymentInsideCallback() {
		SalaryPaymentResponse response = response();
		String payload = "{\"workAssignmentId\":789}";

		when(processor.process(ServiceCode.FARM, REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenReturn(payload);

		executeCallback();

		IdempotencyResponse result = service.pay(ServiceCode.FARM, REQUEST);

		assertThat(result.statusCode()).isEqualTo(200);
		assertThat(result.responsePayload()).isEqualTo(payload);
	}

	@ParameterizedTest
	@EnumSource(value = ServiceCode.class, names = "INSURANCE")
	@NullSource
	@DisplayName("농업 이외 호출자는 멱등성 조회 전에 거절한다")
	void rejectsNonFarmCaller(ServiceCode serviceCode) {
		assertThatThrownBy(() -> service.pay(serviceCode, REQUEST)).isInstanceOfSatisfying(
			ResponseStatusException.class, exception -> assertThat(exception.getStatusCode().value()).isEqualTo(403));

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("지급 실패를 정상 응답으로 바꾸지 않는다")
	void propagatesProcessorFailure() {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.CONFLICT, "급여 지급 실패");

		when(processor.process(ServiceCode.FARM, REQUEST)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.FARM, REQUEST)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("응답 직렬화 실패를 트랜잭션 호출부로 전달한다")
	void propagatesSerializationFailure() {
		SalaryPaymentResponse response = response();
		IllegalStateException failure = new IllegalStateException("직렬화 실패");

		when(processor.process(ServiceCode.FARM, REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.pay(ServiceCode.FARM, REQUEST)).isSameAs(failure);
	}

	private BiPredicate<String, String> captureLegacyMatcher(SalaryPaymentRequest request) {
		returnStoredResponse();
		service.pay(ServiceCode.FARM, request);

		verify(idempotencyService).execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), eq("salary:789"), anyString(),
			legacyMatcher.capture(), any());

		return legacyMatcher.getValue();
	}

	private void returnStoredResponse() {
		when(idempotencyService.execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), anyString(), anyString(), any(),
			any())).thenReturn(STORED_RESPONSE);
	}

	private void executeCallback() {
		when(idempotencyService.execute(eq(ClientService.FARM), eq("SALARY_PAYMENT"), eq("salary:789"), anyString(),
			any(), any())).thenAnswer(invocation -> {
			Function<Long, IdempotencyResponse> action = invocation.getArgument(5);

			return action.apply(501L);
		});
	}

	private static Stream<SalaryPaymentRequest> changedRequests() {
		return Stream.of(new SalaryPaymentRequest(789L, "102", "42", EMPLOYER_GRANT, WORKER_GRANT, 120_000L),
			new SalaryPaymentRequest(789L, "101", "43", EMPLOYER_GRANT, WORKER_GRANT, 120_000L),
			new SalaryPaymentRequest(789L, "101", "42", "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", WORKER_GRANT, 120_000L),
			new SalaryPaymentRequest(789L, "101", "42", EMPLOYER_GRANT, "dddddddd-eeee-4fff-8aaa-bbbbbbbbbbbb",
				120_000L), new SalaryPaymentRequest(789L, "101", "42", EMPLOYER_GRANT, WORKER_GRANT, 240_000L),
			new SalaryPaymentRequest(789L, "101", "42", EMPLOYER_GRANT, WORKER_GRANT, 120_000L, 2L));
	}

	private static SalaryPaymentResponse response() {
		return new SalaryPaymentResponse(789L, "33333333-4444-4555-8666-777777777777",
			"cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa", "dddddddd-eeee-4fff-8aaa-bbbbbbbbbbbb", 120_000L, "KRW",
			OffsetDateTime.parse("2026-12-03T09:00:00+09:00"));
	}
}