package com.wonday.wonbankapi.notification.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.wonday.wonbankapi.customer.dto.CustomerMeResponse;
import com.wonday.wonbankapi.customer.service.CustomerQueryService;
import com.wonday.wonbankapi.notification.sse.BankNotificationSseRegistry;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("은행 알림 SSE 구독 서비스 단위 테스트")
class BankNotificationStreamServiceTest {

	private static final Long CUSTOMER_ID = 20L;

	@Mock
	private CustomerQueryService customerQueryService;

	@Mock
	private BankNotificationSseRegistry registry;

	@Mock
	private SseEmitter emitter;

	private BankNotificationStreamService service;
	private MockHttpSession session;

	@BeforeEach
	void setUp() {
		service = new BankNotificationStreamService(customerQueryService, registry);

		session = new MockHttpSession();
	}

	@Test
	@DisplayName("DB 고객 상태를 확인한 뒤 같은 고객 ID와 세션으로 연결을 연다")
	void checksCustomerBeforeOpeningStream() {
		stubActiveCustomer();

		when(registry.open(CUSTOMER_ID, session)).thenReturn(emitter);

		SseEmitter result = service.subscribe(CUSTOMER_ID, session);

		assertThat(result).isSameAs(emitter);

		InOrder order = inOrder(customerQueryService, registry);

		order.verify(customerQueryService).me(CUSTOMER_ID);
		order.verify(registry).open(CUSTOMER_ID, session);
		order.verifyNoMoreInteractions();
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0L, -1L})
	@DisplayName("고객 ID가 없거나 0 이하이면 DB 조회와 연결 생성 전에 401로 거절한다")
	void rejectsInvalidCustomerId(Long customerId) {
		assertHttpStatus(() -> service.subscribe(customerId, session), 401);

		verifyNoInteractions(customerQueryService, registry);
	}

	@Test
	@DisplayName("세션이 없으면 DB 조회와 연결 생성 전에 401로 거절한다")
	void rejectsMissingSession() {
		assertHttpStatus(() -> service.subscribe(CUSTOMER_ID, null), 401);

		verifyNoInteractions(customerQueryService, registry);
	}

	@ParameterizedTest
	@ValueSource(ints = {401, 403})
	@DisplayName("고객 조회가 삭제·정지·탈퇴 등을 이유로 거절되면 연결을 열지 않는다")
	void doesNotOpenWhenCustomerCheckFails(int status) {
		ResponseStatusException failure = new ResponseStatusException(HttpStatus.valueOf(status), "테스트 고객 조회 거절");

		when(customerQueryService.me(CUSTOMER_ID)).thenThrow(failure);

		assertThatThrownBy(() -> service.subscribe(CUSTOMER_ID, session)).isSameAs(failure);

		verifyNoInteractions(registry);
	}

	@Test
	@DisplayName("고객 조회 중 DB 오류가 발생하면 연결을 열지 않고 예외를 전달한다")
	void propagatesCustomerQueryFailure() {
		IllegalStateException failure = new IllegalStateException("테스트 고객 조회 실패");

		when(customerQueryService.me(CUSTOMER_ID)).thenThrow(failure);

		assertThatThrownBy(() -> service.subscribe(CUSTOMER_ID, session)).isSameAs(failure);

		verifyNoInteractions(registry);
	}

	@ParameterizedTest
	@ValueSource(ints = {401, 429})
	@DisplayName("세션 인증 불일치와 연결 수 초과 오류를 그대로 전달한다")
	void propagatesRegistryRejection(int status) {
		stubActiveCustomer();

		ResponseStatusException failure = new ResponseStatusException(HttpStatus.valueOf(status), "테스트 연결 거절");

		when(registry.open(CUSTOMER_ID, session)).thenThrow(failure);

		assertThatThrownBy(() -> service.subscribe(CUSTOMER_ID, session)).isSameAs(failure);

		verify(registry).open(CUSTOMER_ID, session);
	}

	private void stubActiveCustomer() {
		when(customerQueryService.me(CUSTOMER_ID)).thenReturn(
			CustomerMeResponse.from(TestFixtures.customer(CUSTOMER_ID)));
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}
}