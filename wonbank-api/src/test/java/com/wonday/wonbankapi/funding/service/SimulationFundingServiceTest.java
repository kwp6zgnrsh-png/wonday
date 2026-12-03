package com.wonday.wonbankapi.funding.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerRole;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.funding.dto.SimulationFundingRequest;
import com.wonday.wonbankapi.funding.dto.SimulationFundingResponse;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.support.TestFixtures;

import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("모의 자금 공급 서비스 단위 테스트")
class SimulationFundingServiceTest {

	private static final Long ADMIN_ID = 1L;

	private static final String FUNDING_REF = "11111111-2222-4333-8444-555555555555";

	private static final String ACCOUNT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	// Python hashlib와 길이 접두사 인코딩으로 독립 계산한 v1 값.
	private static final String FINGERPRINT_V1 = "4858f6a581166925f9fea4fa1e710646f116b0e273db644bd7e223a5c2697f49";

	private static final SimulationFundingRequest REQUEST = new SimulationFundingRequest(FUNDING_REF, 10_000L);

	private static final IdempotencyResponse STORED_RESPONSE = new IdempotencyResponse(200, "{\"stored\":true}");

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private IdempotencyService idempotencyService;

	@Mock
	private SimulationFundingProcessor processor;

	@Mock
	private ObjectMapper objectMapper;

	private SimulationFundingService service;
	private BankCustomer administrator;

	@BeforeEach
	void setUp() {
		service = serviceWithTarget(ACCOUNT_REF);

		administrator = TestFixtures.customer(ADMIN_ID);

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.ADMIN);
	}

	@Test
	@DisplayName("활성 관리자의 요청을 기존 멱등성 작업명과 v1 지문으로 전달한다")
	void delegatesWithCompatibleIdempotencyValues() {
		allowAdministrator();
		returnStoredResponse();

		IdempotencyResponse result = service.fund(ADMIN_ID, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);

		verify(idempotencyService).execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF),
			eq(FINGERPRINT_V1), any());
	}

	@Test
	@DisplayName("멱등성 서비스가 기존 응답을 반환하면 처리 서비스를 실행하지 않는다")
	void replayDoesNotExecuteProcessor() {
		allowAdministrator();
		returnStoredResponse();

		IdempotencyResponse result = service.fund(ADMIN_ID, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);

		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("새 요청은 멱등성 콜백 안에서 처리하고 JSON 응답을 저장한다")
	void executesProcessorInsideCallback() {
		allowAdministrator();

		SimulationFundingResponse response = new SimulationFundingResponse(FUNDING_REF,
			"22222222-3333-4444-8555-666666666666", ACCOUNT_REF, 10_000L, "KRW",
			OffsetDateTime.parse("2026-12-02T12:00:00+09:00"));

		String payload = "{\"fundingRef\":\"" + FUNDING_REF + "\"}";

		when(processor.process(REQUEST)).thenReturn(response);
		when(objectMapper.writeValueAsString(response)).thenReturn(payload);

		executeCallback();

		IdempotencyResponse result = service.fund(ADMIN_ID, REQUEST);

		assertThat(result.statusCode()).isEqualTo(200);
		assertThat(result.responsePayload()).isEqualTo(payload);

		verify(processor).process(REQUEST);
		verify(objectMapper).writeValueAsString(response);
	}

	@Test
	@DisplayName("비로그인 요청은 멱등성 조회 전에 401로 거절한다")
	void rejectsMissingAdministratorId() {
		assertHttpStatus(() -> service.fund(null, REQUEST), 401);

		verifyNoInteractions(customers, idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("DB에 관리자가 없으면 멱등성 조회 전에 401로 거절한다")
	void rejectsDeletedAdministrator() {
		when(customers.findById(ADMIN_ID)).thenReturn(Optional.empty());

		assertHttpStatus(() -> service.fund(ADMIN_ID, REQUEST), 401);

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("DB에서 관리자 권한이 해제된 고객은 403으로 거절한다")
	void rejectsRevokedAdministrator() {
		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.CUSTOMER);
		allowAdministrator();

		assertHttpStatus(() -> service.fund(ADMIN_ID, REQUEST), 403);

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지 또는 탈퇴 상태의 관리자는 403으로 거절한다")
	void rejectsInactiveAdministrator(CustomerStatus status) {
		ReflectionTestUtils.setField(administrator, "status", status);
		allowAdministrator();

		assertHttpStatus(() -> service.fund(ADMIN_ID, REQUEST), 403);

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("동일한 요청도 호출할 때마다 현재 DB의 관리자 권한을 확인한다")
	void rechecksAdministratorBeforeReplay() {
		when(customers.findById(ADMIN_ID)).thenReturn(Optional.of(administrator)).thenReturn(Optional.empty());

		returnStoredResponse();

		assertThat(service.fund(ADMIN_ID, REQUEST)).isSameAs(STORED_RESPONSE);

		assertHttpStatus(() -> service.fund(ADMIN_ID, REQUEST), 401);

		verify(customers, times(2)).findById(ADMIN_ID);

		verify(idempotencyService, times(1)).execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF),
			anyString(), any());

		verifyNoInteractions(processor);
	}

	@Test
	@DisplayName("금액이나 충전 대상 계좌가 달라지면 요청 지문도 달라진다")
	void differentAmountOrAccountChangesFingerprint() {
		allowAdministrator();
		returnStoredResponse();

		service.fund(ADMIN_ID, REQUEST);

		service.fund(ADMIN_ID, new SimulationFundingRequest(FUNDING_REF, 20_000L));

		SimulationFundingService otherTargetService = serviceWithTarget("bbbbbbbb-cccc-4ddd-8eee-ffffffffffff");
		otherTargetService.fund(ADMIN_ID, REQUEST);

		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(3)).execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF),
			fingerprints.capture(), any());

		List<String> values = fingerprints.getAllValues();

		assertThat(values).doesNotHaveDuplicates();
		assertThat(values.getFirst()).isEqualTo(FINGERPRINT_V1);
	}

	@Test
	@DisplayName("설정 UUID의 대소문자 차이는 요청 지문에 영향을 주지 않는다")
	void normalizesConfiguredAccountReference() {
		allowAdministrator();
		returnStoredResponse();

		service.fund(ADMIN_ID, REQUEST);

		SimulationFundingService uppercaseService = serviceWithTarget("AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE");
		uppercaseService.fund(ADMIN_ID, REQUEST);

		verify(idempotencyService, times(2)).execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF),
			eq(FINGERPRINT_V1), any());
	}

	@Test
	@DisplayName("처리 서비스의 실패를 정상 응답으로 바꾸지 않는다")
	void propagatesProcessorFailure() {
		allowAdministrator();

		IllegalStateException failure = new IllegalStateException("테스트용 처리 실패");

		when(processor.process(REQUEST)).thenThrow(failure);
		executeCallback();

		assertThatThrownBy(() -> service.fund(ADMIN_ID, REQUEST)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("JSON 직렬화 실패를 멱등성 트랜잭션 밖으로 전달한다")
	void propagatesSerializationFailure() {
		allowAdministrator();

		SimulationFundingResponse response = new SimulationFundingResponse(FUNDING_REF,
			"22222222-3333-4444-8555-666666666666", ACCOUNT_REF, 10_000L, "KRW",
			OffsetDateTime.parse("2026-12-02T12:00:00+09:00"));

		IllegalStateException failure = new IllegalStateException("테스트용 직렬화 실패");

		when(processor.process(REQUEST)).thenReturn(response);
		when(objectMapper.writeValueAsString(response)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.fund(ADMIN_ID, REQUEST)).isSameAs(failure);
	}

	private SimulationFundingService serviceWithTarget(String accountRef) {
		return new SimulationFundingService(customers, idempotencyService, processor, objectMapper, accountRef);
	}

	private void allowAdministrator() {
		when(customers.findById(ADMIN_ID)).thenReturn(Optional.of(administrator));
	}

	private void returnStoredResponse() {
		when(idempotencyService.execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF), anyString(),
			any())).thenReturn(STORED_RESPONSE);
	}

	private void executeCallback() {
		when(idempotencyService.execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF), anyString(),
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