package com.wonday.wonbankapi.funding.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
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
import org.springframework.http.HttpStatus;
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
@DisplayName("관리자 모의 자금 공급 서비스 단위 테스트")
class SimulationFundingServiceTest {

	private static final Long ADMIN_ID = 1L;

	private static final String FUNDING_REF = "11111111-2222-4333-8444-555555555555";

	private static final String ACCOUNT_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String OTHER_ACCOUNT_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	// Python hashlib와 길이 접두사 인코딩으로 독립 계산한 v1 값.
	private static final String FINGERPRINT_V1 = "4858f6a581166925f9fea4fa1e710646f116b0e273db644bd7e223a5c2697f49";

	private static final SimulationFundingRequest REQUEST = new SimulationFundingRequest(FUNDING_REF, ACCOUNT_REF,
		10_000L);

	private static final String RESPONSE_JSON = """
		{
		  "fundingRef": "11111111-2222-4333-8444-555555555555",
		  "transactionRef": "33333333-4444-4555-8666-777777777777",
		  "accountRef": "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
		  "amount": 10000,
		  "currency": "KRW",
		  "completedAt": "2026-12-03T09:00:00+09:00"
		}
		""";

	private static final IdempotencyResponse STORED_RESPONSE = new IdempotencyResponse(200, RESPONSE_JSON);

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
		service = new SimulationFundingService(customers, idempotencyService, processor, objectMapper);

		administrator = TestFixtures.customer(ADMIN_ID);

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.ADMIN);
	}

	@Test
	@DisplayName("요청 계좌를 포함한 기존 v1 지문과 공급 참조값을 전달한다")
	void delegatesWithCompatibleFingerprint() {
		allowAdministrator();
		returnStoredResponse();

		IdempotencyResponse result = service.fund(ADMIN_ID, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);

		verify(idempotencyService).execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF),
			eq(FINGERPRINT_V1), any());
	}

	@Test
	@DisplayName("완료 응답 재조회에서는 충전과 직렬화를 다시 실행하지 않는다")
	void replayDoesNotExecuteFunding() {
		allowAdministrator();
		returnStoredResponse();

		IdempotencyResponse result = service.fund(ADMIN_ID, REQUEST);

		assertThat(result).isSameAs(STORED_RESPONSE);
		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("새 요청은 멱등성 콜백 안에서 충전하고 응답을 직렬화한다")
	void executesFundingInsideCallback() {
		allowAdministrator();

		SimulationFundingResponse response = response();

		when(processor.process(REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenReturn(RESPONSE_JSON);

		executeCallback();

		IdempotencyResponse result = service.fund(ADMIN_ID, REQUEST);

		assertThat(result.statusCode()).isEqualTo(200);
		assertThat(result.responsePayload()).isEqualTo(RESPONSE_JSON);

		verify(processor).process(REQUEST);
		verify(objectMapper).writeValueAsString(response);
	}

	@Test
	@DisplayName("로그인 정보가 없으면 고객 조회와 충전 전에 401을 반환한다")
	void rejectsMissingAuthentication() {
		assertHttpStatus(() -> service.fund(null, REQUEST), 401);

		verifyNoInteractions(customers, idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("현재 고객이 존재하지 않으면 401을 반환한다")
	void rejectsMissingAdministrator() {
		when(customers.findById(ADMIN_ID)).thenReturn(Optional.empty());

		assertHttpStatus(() -> service.fund(ADMIN_ID, REQUEST), 401);

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("현재 관리자 권한이 없으면 멱등성 조회 전에 403을 반환한다")
	void rejectsNonAdministrator() {
		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.CUSTOMER);

		allowAdministrator();

		assertHttpStatus(() -> service.fund(ADMIN_ID, REQUEST), 403);

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = "ACTIVE", mode = EnumSource.Mode.EXCLUDE)
	@DisplayName("활성 상태가 아닌 관리자는 충전하거나 결과를 재조회할 수 없다")
	void rejectsInactiveAdministrator(CustomerStatus status) {
		ReflectionTestUtils.setField(administrator, "status", status);

		allowAdministrator();

		assertHttpStatus(() -> service.fund(ADMIN_ID, REQUEST), 403);

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("관리자 권한이 해제되면 기존 성공 응답 재조회도 거절한다")
	void rejectsReplayAfterRoleRevocation() {
		allowAdministrator();
		returnStoredResponse();

		assertThat(service.fund(ADMIN_ID, REQUEST)).isSameAs(STORED_RESPONSE);

		ReflectionTestUtils.setField(administrator, "customerRole", CustomerRole.CUSTOMER);

		assertHttpStatus(() -> service.fund(ADMIN_ID, REQUEST), 403);

		verify(idempotencyService, times(1)).execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF),
			eq(FINGERPRINT_V1), any());

		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("요청이 없으면 멱등성 처리를 시작하지 않는다")
	void rejectsNullRequest() {
		allowAdministrator();

		assertThatNullPointerException().isThrownBy(() -> service.fund(ADMIN_ID, null))
			.withMessage("모의 자금 공급 요청이 필요합니다.");

		verifyNoInteractions(idempotencyService, processor, objectMapper);
	}

	@Test
	@DisplayName("같은 공급 참조값에서 계좌나 금액이 달라지면 지문도 다르다")
	void changedAccountOrAmountChangesFingerprint() {
		allowAdministrator();
		returnStoredResponse();

		service.fund(ADMIN_ID, REQUEST);

		service.fund(ADMIN_ID, new SimulationFundingRequest(FUNDING_REF, OTHER_ACCOUNT_REF, 10_000L));

		service.fund(ADMIN_ID, new SimulationFundingRequest(FUNDING_REF, ACCOUNT_REF, 20_000L));

		ArgumentCaptor<String> fingerprints = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(3)).execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF),
			fingerprints.capture(), any());

		assertThat(fingerprints.getAllValues()).hasSize(3).doesNotHaveDuplicates();

		assertThat(fingerprints.getAllValues().getFirst()).isEqualTo(FINGERPRINT_V1);
	}

	@Test
	@DisplayName("다른 공급 참조값은 별도의 멱등성 요청 키를 사용한다")
	void separatesFundingReferences() {
		allowAdministrator();
		returnStoredResponse();

		String otherFundingRef = "22222222-3333-4444-8555-666666666666";

		service.fund(ADMIN_ID, REQUEST);

		service.fund(ADMIN_ID, new SimulationFundingRequest(otherFundingRef, ACCOUNT_REF, 10_000L));

		ArgumentCaptor<String> keys = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService, times(2)).execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), keys.capture(),
			anyString(), any());

		assertThat(keys.getAllValues()).containsExactly(FUNDING_REF, otherFundingRef);
	}

	@Test
	@DisplayName("대상 계좌 UUID의 대소문자 차이는 같은 지문으로 처리한다")
	void normalizesAccountReference() {
		allowAdministrator();
		returnStoredResponse();

		SimulationFundingRequest uppercaseRequest = new SimulationFundingRequest(FUNDING_REF,
			"AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE", 10_000L);

		service.fund(ADMIN_ID, REQUEST);
		service.fund(ADMIN_ID, uppercaseRequest);

		verify(idempotencyService, times(2)).execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF),
			eq(FINGERPRINT_V1), any());
	}

	@Test
	@DisplayName("멱등성 충돌을 정상 응답으로 바꾸지 않는다")
	void propagatesIdempotencyConflict() {
		allowAdministrator();

		ResponseStatusException failure = new ResponseStatusException(HttpStatus.CONFLICT,
			"같은 요청 키를 다른 요청 내용에 사용할 수 없습니다.");

		when(idempotencyService.execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF),
			eq(FINGERPRINT_V1), any())).thenThrow(failure);

		assertThatThrownBy(() -> service.fund(ADMIN_ID, REQUEST)).isSameAs(failure);

		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("충전 처리 실패를 트랜잭션 호출부로 전달한다")
	void propagatesProcessorFailure() {
		allowAdministrator();

		ResponseStatusException failure = new ResponseStatusException(HttpStatus.CONFLICT, "테스트용 충전 실패");

		when(processor.process(REQUEST)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.fund(ADMIN_ID, REQUEST)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("응답 직렬화 실패를 트랜잭션 호출부로 전달한다")
	void propagatesSerializationFailure() {
		allowAdministrator();

		SimulationFundingResponse response = response();

		IllegalStateException failure = new IllegalStateException("테스트용 직렬화 실패");

		when(processor.process(REQUEST)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenThrow(failure);

		executeCallback();

		assertThatThrownBy(() -> service.fund(ADMIN_ID, REQUEST)).isSameAs(failure);
	}

	private void allowAdministrator() {
		when(customers.findById(ADMIN_ID)).thenReturn(Optional.of(administrator));
	}

	private void returnStoredResponse() {
		when(idempotencyService.execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), anyString(), anyString(),
			any())).thenReturn(STORED_RESPONSE);
	}

	private void executeCallback() {
		when(idempotencyService.execute(eq(ClientService.WONBANK), eq("MOCK_FUNDING"), eq(FUNDING_REF), anyString(),
			any())).thenAnswer(invocation -> {
			Function<Long, IdempotencyResponse> action = invocation.getArgument(4);

			return action.apply(501L);
		});
	}

	private SimulationFundingResponse response() {
		return new SimulationFundingResponse(FUNDING_REF, "33333333-4444-4555-8666-777777777777", ACCOUNT_REF, 10_000L,
			"KRW", OffsetDateTime.parse("2026-12-03T09:00:00+09:00"));
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}
}