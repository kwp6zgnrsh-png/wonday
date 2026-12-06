package com.wonday.insurance.banklink;

import com.wonday.insurance.banking.WonbankAccountGrantVerificationClient;
import com.wonday.insurance.banking.WonbankAccountGrantVerificationRequest;
import com.wonday.insurance.banking.WonbankAccountGrantVerificationResponse;
import com.wonday.insurance.banking.WonbankCommunicationException;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;
import com.wonday.insurance.banking.WonbankCommunicationException.Reason;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 계좌 연결 등록 흐름 단위 테스트")
class WonbankAccountLinkServiceTest {

	private static final long MEMBER_ID = 42L;

	private static final String CUSTOMER_REF = "11111111-1111-4111-8111-111111111111";

	private static final String ACCOUNT_REF = "22222222-2222-4222-8222-222222222222";

	private static final String GRANT_REF = "33333333-3333-4333-8333-333333333333";

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 1, 0, 0);

	@Mock
	private WonbankAccountLinkPreparationService preparations;

	@Mock
	private WonbankAccountGrantVerificationClient client;

	@Mock
	private WonbankAccountLinkStore store;

	private WonbankAccountLinkService service;

	private WonbankAccountLinkRequest request;
	private WonbankAccountLinkPreparation preparation;
	private WonbankAccountGrantVerificationResponse response;

	@BeforeEach
	void setUp() {
		service = new WonbankAccountLinkService(preparations, client, store);

		request = new WonbankAccountLinkRequest(ACCOUNT_REF, GRANT_REF);

		preparation = new WonbankAccountLinkPreparation(MEMBER_ID, 7L, 9L, CUSTOMER_REF,
			new WonbankAccountGrantVerificationRequest("42", ACCOUNT_REF, GRANT_REF, Purpose.PREMIUM_PAYMENT), null);

		response = new WonbankAccountGrantVerificationResponse(9L, "42", CUSTOMER_REF, ACCOUNT_REF, GRANT_REF,
			Purpose.PREMIUM_PAYMENT, "v1", null, NOW.minusSeconds(1).atOffset(ZoneOffset.UTC));
	}

	@Test
	@DisplayName("준비와 원격 검증 및 저장을 순서대로 수행하고 저장 결과를 반환한다")
	void connectsInOrder() {
		givenPreparation();
		givenVerification();

		WonbankAccountLink saved = WonbankAccountLink.connect(MEMBER_ID, 7L, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF,
			GRANT_REF, "v1", null, NOW.minusSeconds(1), NOW);

		when(store.confirm(preparation, response)).thenReturn(saved);

		WonbankAccountLinkView view = connect();

		assertThat(view.purpose()).isEqualTo(Purpose.PREMIUM_PAYMENT);
		assertThat(view.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(view.grantRef()).isEqualTo(GRANT_REF);
		assertThat(view.linkedAt()).isEqualTo(
			NOW.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));

		InOrder order = inOrder(preparations, client, store);

		order.verify(preparations).prepare(MEMBER_ID, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF, GRANT_REF);
		order.verify(client).verify(preparation.request(), 9L, CUSTOMER_REF);
		order.verify(store).confirm(preparation, response);

		verifyNoMoreInteractions(preparations, client, store);
	}

	@Test
	@DisplayName("준비 실패 시 원뱅킹 호출과 저장을 하지 않는다")
	void stopsAfterPreparationFailure() {
		IllegalStateException failure = new IllegalStateException("합성 준비 실패");

		when(preparations.prepare(MEMBER_ID, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF, GRANT_REF)).thenThrow(failure);

		assertThatThrownBy(this::connect).isSameAs(failure);

		verifyNoInteractions(client, store);
	}

	@Test
	@DisplayName("원격 검증 시간 초과 시 저장하지 않고 자동 재시도하지 않는다")
	void stopsAfterRemoteFailure() {
		givenPreparation();

		WonbankCommunicationException failure = new WonbankCommunicationException(Reason.TIMEOUT);

		when(client.verify(preparation.request(), 9L, CUSTOMER_REF)).thenThrow(failure);

		assertThatThrownBy(this::connect).isSameAs(failure);

		verify(client, times(1)).verify(preparation.request(), 9L, CUSTOMER_REF);
		verifyNoInteractions(store);
	}

	@Test
	@DisplayName("저장 실패 시 성공 응답을 반환하지 않는다")
	void propagatesStoreFailure() {
		givenPreparation();
		givenVerification();

		IllegalStateException failure = new IllegalStateException("합성 저장 실패");

		when(store.confirm(preparation, response)).thenThrow(failure);

		assertThatThrownBy(this::connect).isSameAs(failure);

		verify(store, times(1)).confirm(preparation, response);
	}

	private void givenPreparation() {
		when(preparations.prepare(MEMBER_ID, Purpose.PREMIUM_PAYMENT, ACCOUNT_REF, GRANT_REF)).thenReturn(preparation);
	}

	private void givenVerification() {
		when(client.verify(preparation.request(), 9L, CUSTOMER_REF)).thenReturn(response);
	}

	private WonbankAccountLinkView connect() {
		return service.connect(MEMBER_ID, Purpose.PREMIUM_PAYMENT, request);
	}
}