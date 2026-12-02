package com.wonday.wonbankapi.onewon.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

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

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository.VerificationTarget;
import com.wonday.wonbankapi.onewon.dto.OneWonConfirmError;
import com.wonday.wonbankapi.onewon.dto.OneWonConfirmResponse;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository;
import com.wonday.wonbankapi.support.TestFixtures;

import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("1원 인증 확인 및 회원 연결 처리")
class OneWonConfirmProcessorTest {

	private static final String VERIFICATION_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String CORRECT_HMAC = "a".repeat(64);
	private static final String WRONG_HMAC = "b".repeat(64);

	private static final Long CUSTOMER_ID = 10L;
	private static final Long ACCOUNT_ID = 100L;
	private static final Long LINK_ID = 200L;

	private static final LocalDateTime NOW = TestFixtures.nowUtc();

	private static final String SUCCESS_JSON = "{\"status\":\"VERIFIED\"}";
	private static final String ERROR_JSON = "{\"code\":\"TEST_ERROR\"}";

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private OneWonVerificationRepository verifications;

	@Mock
	private ExternalMemberLinkRepository links;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private ObjectMapper objectMapper;

	private OneWonConfirmProcessor processor;

	private BankCustomer customer;
	private BankAccount account;
	private OneWonVerification verification;

	@BeforeEach
	void setUp() {
		processor = new OneWonConfirmProcessor(customers, verifications, links, accounts, TestFixtures.CLOCK,
			objectMapper);

		customer = TestFixtures.customer(CUSTOMER_ID);

		account = TestFixtures.account(CUSTOMER_ID);
		ReflectionTestUtils.setField(account, "id", ACCOUNT_ID);

		verification = new OneWonVerification(VERIFICATION_REF, 1L, ClientService.FARM, "42", CUSTOMER_ID, ACCOUNT_ID,
			1000L, CORRECT_HMAC, 5, NOW.minusMinutes(1), NOW.plusMinutes(4));
	}

	@ParameterizedTest
	@EnumSource(ServiceCode.class)
	@DisplayName("번호가 일치하면 회원 연결을 생성하고 인증을 완료한다")
	void createsLinkAndVerifies(ServiceCode serviceCode) {
		ReflectionTestUtils.setField(verification, "clientService", ClientService.valueOf(serviceCode.name()));

		stubLookup(serviceCode);
		stubUnlinkedAccount(serviceCode);
		stubLinkCreation();
		stubSuccessSerialization();

		IdempotencyResponse result = confirm(serviceCode, CORRECT_HMAC);

		assertThat(result).isEqualTo(new IdempotencyResponse(200, SUCCESS_JSON));

		assertThat(verification.getStatus()).isEqualTo(Status.VERIFIED);
		assertThat(verification.getLinkId()).isEqualTo(LINK_ID);
		assertThat(verification.getVerifiedAt()).isEqualTo(NOW);
		assertThat(verification.getFailedAttempts()).isZero();

		ArgumentCaptor<ExternalMemberLink> linkCaptor = ArgumentCaptor.forClass(ExternalMemberLink.class);

		verify(links).saveAndFlush(linkCaptor.capture());

		ExternalMemberLink createdLink = linkCaptor.getValue();

		assertThat(createdLink.getCustomerId()).isEqualTo(CUSTOMER_ID);
		assertThat(createdLink.getServiceCode()).isEqualTo(serviceCode);
		assertThat(createdLink.getExternalMemberId()).isEqualTo("42");
		assertThat(createdLink.getLinkedAt()).isEqualTo(NOW);

		verify(verifications).saveAndFlush(verification);

		ArgumentCaptor<OneWonConfirmResponse> responseCaptor = ArgumentCaptor.forClass(OneWonConfirmResponse.class);

		verify(objectMapper).writeValueAsString(responseCaptor.capture());

		OneWonConfirmResponse response = responseCaptor.getValue();

		assertThat(response.verificationRef()).isEqualTo(VERIFICATION_REF);
		assertThat(response.status()).isEqualTo(Status.VERIFIED);
		assertThat(response.linkId()).isEqualTo(LINK_ID);
		assertThat(response.accountRef()).isEqualTo(account.getAccountRef());
		assertThat(response.verifiedAt()).isEqualTo(
			NOW.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
	}

	@Test
	@DisplayName("같은 고객의 활성 회원 연결이 있으면 새 연결 없이 재사용한다")
	void reusesExistingOwnedLink() {
		ExternalMemberLink existing = new ExternalMemberLink(CUSTOMER_ID, ServiceCode.FARM, "42", NOW.minusDays(1));
		ReflectionTestUtils.setField(existing, "id", LINK_ID);

		stubLookup(ServiceCode.FARM);

		when(links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.FARM, "42")).thenReturn(
			Optional.of(new LinkTarget(LINK_ID, CUSTOMER_ID)));

		when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(Optional.of(existing));

		when(accounts.findForBalanceChangeById(ACCOUNT_ID)).thenReturn(Optional.of(account));

		stubSuccessSerialization();

		assertThat(confirm(ServiceCode.FARM, CORRECT_HMAC).statusCode()).isEqualTo(200);

		assertThat(verification.getLinkId()).isEqualTo(LINK_ID);
		assertThat(verification.getStatus()).isEqualTo(Status.VERIFIED);

		verify(links, never()).saveAndFlush(any(ExternalMemberLink.class));
	}

	@Test
	@DisplayName("번호 불일치는 실패 횟수를 저장하고 남은 횟수를 반환한다")
	void storesWrongCodeAttempt() {
		stubLookup(ServiceCode.FARM);
		stubErrorSerialization();

		IdempotencyResponse result = confirm(ServiceCode.FARM, WRONG_HMAC);

		assertThat(result.statusCode()).isEqualTo(403);
		assertThat(verification.getFailedAttempts()).isEqualTo(1);
		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);

		OneWonConfirmError error = capturedError();

		assertThat(error.code()).isEqualTo("INVALID_VERIFICATION_CODE");
		assertThat(error.remainingAttempts()).isEqualTo(4);

		verify(verifications).saveAndFlush(verification);
		verifyNoInteractions(links, accounts);
	}

	@Test
	@DisplayName("다섯 번 실패하면 잠기고 이후 올바른 번호도 거부한다")
	void locksAfterMaximumFailures() {
		stubLookup(ServiceCode.FARM);
		stubErrorSerialization();

		for (int attempt = 1; attempt < 5; attempt++) {
			assertThat(confirm(ServiceCode.FARM, WRONG_HMAC).statusCode()).isEqualTo(403);
		}

		assertThat(confirm(ServiceCode.FARM, WRONG_HMAC).statusCode()).isEqualTo(429);

		assertThat(confirm(ServiceCode.FARM, CORRECT_HMAC).statusCode()).isEqualTo(429);

		assertThat(verification.getStatus()).isEqualTo(Status.LOCKED);
		assertThat(verification.getFailedAttempts()).isEqualTo(5);

		ArgumentCaptor<OneWonConfirmError> captor = ArgumentCaptor.forClass(OneWonConfirmError.class);

		verify(objectMapper, times(6)).writeValueAsString(captor.capture());

		assertThat(captor.getAllValues().getLast().code()).isEqualTo("ONE_WON_ATTEMPTS_EXCEEDED");
		assertThat(captor.getAllValues().getLast().remainingAttempts()).isZero();

		verifyNoInteractions(links, accounts);
	}

	@ParameterizedTest
	@EnumSource(value = Status.class, names = {"EXPIRED", "VERIFIED", "CANCELLED"})
	@DisplayName("만료·완료·취소된 인증으로 회원 연결을 생성하지 않는다")
	void rejectsUnavailableVerification(Status status) {
		switch (status) {
			case EXPIRED -> ReflectionTestUtils.setField(verification, "expiresAt", NOW);
			case VERIFIED -> verification.verify(CORRECT_HMAC, LINK_ID, NOW);
			case CANCELLED -> verification.cancel(NOW);
			default -> throw new IllegalArgumentException("잘못된 테스트 상태");
		}

		stubLookup(ServiceCode.FARM);
		stubErrorSerialization();

		IdempotencyResponse result = confirm(ServiceCode.FARM, CORRECT_HMAC);

		String expectedCode = switch (status) {
			case EXPIRED -> "ONE_WON_EXPIRED";
			case VERIFIED -> "ONE_WON_ALREADY_VERIFIED";
			case CANCELLED -> "ONE_WON_CANCELLED";
			default -> throw new IllegalArgumentException("잘못된 테스트 상태");
		};

		assertThat(result.statusCode()).isEqualTo(status == Status.EXPIRED ? 410 : 409);
		assertThat(capturedError().code()).isEqualTo(expectedCode);
		assertThat(verification.getFailedAttempts()).isZero();

		verifyNoInteractions(links, accounts);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·해지 고객은 실패 횟수 증가 없이 거부한다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		ReflectionTestUtils.setField(customer, "status", status);
		stubLookup(ServiceCode.FARM);
		stubErrorSerialization();

		assertThat(confirm(ServiceCode.FARM, CORRECT_HMAC).statusCode()).isEqualTo(403);
		assertThat(capturedError().code()).isEqualTo("CUSTOMER_UNAVAILABLE");
		assertThat(verification.getFailedAttempts()).isZero();

		verify(verifications, never()).saveAndFlush(any());
		verifyNoInteractions(links, accounts);
	}

	@Test
	@DisplayName("다른 고객에게 연결된 외부 회원은 연결 완료를 거부한다")
	void rejectsLinkOwnedByAnotherCustomer() {
		stubLookup(ServiceCode.FARM);
		stubErrorSerialization();

		when(links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.FARM, "42")).thenReturn(
			Optional.of(new LinkTarget(999L, 999L)));

		assertThat(confirm(ServiceCode.FARM, CORRECT_HMAC).statusCode()).isEqualTo(409);
		assertThat(capturedError().code()).isEqualTo("EXTERNAL_MEMBER_ALREADY_LINKED");

		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
		assertThat(verification.getLinkId()).isNull();

		verify(links, never()).saveAndFlush(any(ExternalMemberLink.class));
		verifyNoInteractions(accounts);
	}

	@Test
	@DisplayName("기존 회원 연결이 잠금 전에 철회되면 새 연결을 만들지 않는다")
	void rejectsRevokedExistingLink() {
		ExternalMemberLink existing = new ExternalMemberLink(CUSTOMER_ID, ServiceCode.FARM, "42", NOW.minusDays(1));
		ReflectionTestUtils.setField(existing, "id", LINK_ID);
		existing.revoke(NOW);

		stubLookup(ServiceCode.FARM);
		stubErrorSerialization();

		when(links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.FARM, "42")).thenReturn(
			Optional.of(new LinkTarget(LINK_ID, CUSTOMER_ID)));

		when(links.findForGrantByIdAndCustomerId(LINK_ID, CUSTOMER_ID)).thenReturn(Optional.of(existing));

		assertThat(confirm(ServiceCode.FARM, CORRECT_HMAC).statusCode()).isEqualTo(409);
		assertThat(capturedError().code()).isEqualTo("MEMBER_LINK_CHANGED");

		verify(links, never()).saveAndFlush(any(ExternalMemberLink.class));
		verifyNoInteractions(accounts);
	}

	@ParameterizedTest
	@EnumSource(value = AccountStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·폐쇄 계좌는 회원 연결을 생성하지 않는다")
	void rejectsInactiveAccount(AccountStatus status) {
		ReflectionTestUtils.setField(account, "status", status);

		stubLookup(ServiceCode.FARM);
		stubUnlinkedAccount(ServiceCode.FARM);
		stubErrorSerialization();

		assertThat(confirm(ServiceCode.FARM, CORRECT_HMAC).statusCode()).isEqualTo(409);
		assertThat(capturedError().code()).isEqualTo("ACCOUNT_UNAVAILABLE");

		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
		verify(links, never()).saveAndFlush(any(ExternalMemberLink.class));
	}

	@Test
	@DisplayName("계좌 잠금을 기다리는 동안 만료되면 연결을 생성하지 않는다")
	void expiresWhileWaitingForLocks() {
		Clock lateClock = mock(Clock.class);

		when(lateClock.withZone(ZoneOffset.UTC)).thenReturn(lateClock);
		when(lateClock.getZone()).thenReturn(ZoneOffset.UTC);
		when(lateClock.instant()).thenReturn(NOW.toInstant(ZoneOffset.UTC),
			NOW.plusMinutes(4).toInstant(ZoneOffset.UTC));

		processor = new OneWonConfirmProcessor(customers, verifications, links, accounts, lateClock, objectMapper);

		stubLookup(ServiceCode.FARM);
		stubUnlinkedAccount(ServiceCode.FARM);
		stubErrorSerialization();

		assertThat(confirm(ServiceCode.FARM, CORRECT_HMAC).statusCode()).isEqualTo(410);

		assertThat(verification.getStatus()).isEqualTo(Status.EXPIRED);
		assertThat(capturedError().code()).isEqualTo("ONE_WON_EXPIRED");

		verify(verifications).saveAndFlush(verification);
		verify(links, never()).saveAndFlush(any(ExternalMemberLink.class));
	}

	@Test
	@DisplayName("인증 요청이 없으면 404이며 다른 자원을 변경하지 않는다")
	void rejectsMissingVerification() {
		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(Optional.of(customer));

		when(verifications.findForConfirmationByVerificationRefAndClientServiceAndExternalMemberId(VERIFICATION_REF,
			ClientService.FARM, "42")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> confirm(ServiceCode.FARM, CORRECT_HMAC)).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));

		verifyNoInteractions(links, accounts, objectMapper);
	}

	@Test
	@DisplayName("회원 연결 저장 실패를 숨기지 않고 상위 트랜잭션에 전달한다")
	void propagatesLinkSaveFailure() {
		stubLookup(ServiceCode.FARM);
		stubUnlinkedAccount(ServiceCode.FARM);

		IllegalStateException failure = new IllegalStateException("테스트 회원 연결 저장 실패");

		when(links.saveAndFlush(any(ExternalMemberLink.class))).thenThrow(failure);

		assertThatThrownBy(() -> confirm(ServiceCode.FARM, CORRECT_HMAC)).isSameAs(failure);

		assertThat(verification.getStatus()).isEqualTo(Status.PENDING);
		verify(verifications, never()).saveAndFlush(any());
		verifyNoInteractions(objectMapper);
	}

	private IdempotencyResponse confirm(ServiceCode serviceCode, String candidateHmac) {
		return processor.confirm(serviceCode, VERIFICATION_REF, "42", CUSTOMER_ID, ACCOUNT_ID, candidateHmac);
	}

	private void stubLookup(ServiceCode serviceCode) {
		when(customers.findForAccountGrantById(CUSTOMER_ID)).thenReturn(Optional.of(customer));

		when(verifications.findForConfirmationByVerificationRefAndClientServiceAndExternalMemberId(VERIFICATION_REF,
			ClientService.valueOf(serviceCode.name()), "42")).thenReturn(Optional.of(verification));
	}

	private void stubUnlinkedAccount(ServiceCode serviceCode) {
		when(links.findTargetByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(serviceCode, "42")).thenReturn(
			Optional.empty());

		when(accounts.findForBalanceChangeById(ACCOUNT_ID)).thenReturn(Optional.of(account));
	}

	private void stubLinkCreation() {
		when(links.saveAndFlush(any(ExternalMemberLink.class))).thenAnswer(invocation -> {
			ExternalMemberLink link = invocation.getArgument(0);
			ReflectionTestUtils.setField(link, "id", LINK_ID);
			return link;
		});
	}

	private void stubSuccessSerialization() {
		when(objectMapper.writeValueAsString(any(OneWonConfirmResponse.class))).thenReturn(SUCCESS_JSON);
	}

	private void stubErrorSerialization() {
		when(objectMapper.writeValueAsString(any(OneWonConfirmError.class))).thenReturn(ERROR_JSON);
	}

	private OneWonConfirmError capturedError() {
		ArgumentCaptor<OneWonConfirmError> captor = ArgumentCaptor.forClass(OneWonConfirmError.class);

		verify(objectMapper).writeValueAsString(captor.capture());

		return captor.getValue();
	}

	private record LinkTarget(Long id, Long customerId) implements VerificationTarget {

		@Override
		public Long getId() {
			return id;
		}

		@Override
		public Long getCustomerId() {
			return customerId;
		}
	}
}