package com.wonday.wonbankapi.onewon.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.TransferTarget;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.IdentityType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.onewon.crypto.OneWonCodeCrypto;
import com.wonday.wonbankapi.onewon.dto.OneWonStartRequest;
import com.wonday.wonbankapi.onewon.dto.OneWonStartResponse;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.CodeCheckResult;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;

@ExtendWith(MockitoExtension.class)
@DisplayName("1원 인증 시작 처리")
class OneWonStartProcessorTest {

	private static final Long REQUEST_ID = 1L;
	private static final Long CUSTOMER_ID = 10L;
	private static final Long ACCOUNT_ID = 100L;
	private static final Long TRANSACTION_ID = 1000L;

	private static final String IDENTITY_HMAC = "a".repeat(64);
	private static final String ACCOUNT_HMAC = "b".repeat(64);
	private static final String CODE_HMAC = "c".repeat(64);
	private static final String CODE = "000123";

	private static final LocalDateTime NOW = TestFixtures.nowUtc();

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private BankAccountRepository accounts;

	@Mock
	private ExternalMemberLinkRepository links;

	@Mock
	private OneWonVerificationRepository verifications;

	@Mock
	private OneWonCodeGenerator codeGenerator;

	@Mock
	private OneWonCodeCrypto codeCrypto;

	@Mock
	private OneWonTransferService transferService;

	private OneWonStartProcessor processor;
	private BankCustomer customer;
	private OneWonStartRequest request;

	@BeforeEach
	void setUp() {
		processor = new OneWonStartProcessor(customers, accounts, links, verifications, codeGenerator, codeCrypto,
			transferService, TestFixtures.CLOCK);

		customer = TestFixtures.customer(CUSTOMER_ID);

		request = new OneWonStartRequest("42", customer.getName(), NationalityType.DOMESTIC, customer.getPhone(),
			TestFixtures.IDENTITY_NUMBER, "020", TestFixtures.ACCOUNT_NUMBER);
	}

	@ParameterizedTest
	@EnumSource(ServiceCode.class)
	@DisplayName("회원 정보와 본인 계좌가 일치하면 입금 후 5분간 유효한 인증을 저장한다")
	void createsVerification(ServiceCode serviceCode) {
		stubMatchedResources(serviceCode, Optional.empty());
		stubPending(serviceCode, Optional.empty());
		stubSuccessfulTransfer(serviceCode);

		OneWonStartResponse response = start(serviceCode);
		OneWonVerification saved = capturedVerification();

		assertThat(response.status()).isEqualTo(Status.PENDING);
		assertThat(response.verificationRef()).isEqualTo(saved.getVerificationRef());
		assertThat(response.createdAt()).isEqualTo(
			NOW.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
		assertThat(response.expiresAt()).isEqualTo(response.createdAt().plusMinutes(5));

		assertThat(saved.getRequestId()).isEqualTo(REQUEST_ID);
		assertThat(saved.getClientService()).isEqualTo(ClientService.valueOf(serviceCode.name()));
		assertThat(saved.getExternalMemberId()).isEqualTo("42");
		assertThat(saved.getCustomerId()).isEqualTo(CUSTOMER_ID);
		assertThat(saved.getAccountId()).isEqualTo(ACCOUNT_ID);
		assertThat(saved.getTransactionId()).isEqualTo(TRANSACTION_ID);
		assertThat(saved.getMaxAttempts()).isEqualTo(5);
		assertThat(saved.getFailedAttempts()).isZero();
		assertThat(saved.getCreatedAt()).isEqualTo(NOW);
		assertThat(saved.getExpiresAt()).isEqualTo(NOW.plusMinutes(5));
		assertThat(saved.getLinkId()).isNull();

		assertThat(saved.checkCode(CODE_HMAC, NOW)).isEqualTo(CodeCheckResult.MATCHED);

		verify(transferService).transfer(ClientService.valueOf(serviceCode.name()), response.verificationRef(),
			CUSTOMER_ID, ACCOUNT_ID, "원뱅킹000123");

		// 인증 시작 단계에서는 회원 연결을 생성하지 않는다.
		verify(links, never()).saveAndFlush(any(ExternalMemberLink.class));
	}

	@Test
	@DisplayName("외국인 고객은 외국인등록번호 유형으로 대조할 수 있다")
	void createsVerificationForForeignCustomer() {
		ReflectionTestUtils.setField(customer, "nationalityType", NationalityType.FOREIGN);
		ReflectionTestUtils.setField(customer, "identityType", IdentityType.FOREIGN_REGISTRATION_NUMBER);

		request = new OneWonStartRequest("42", customer.getName(), NationalityType.FOREIGN, customer.getPhone(),
			TestFixtures.IDENTITY_NUMBER, "020", TestFixtures.ACCOUNT_NUMBER);

		stubMatchedResources(ServiceCode.FARM, Optional.empty());
		stubPending(ServiceCode.FARM, Optional.empty());
		stubSuccessfulTransfer(ServiceCode.FARM);

		assertThat(start(ServiceCode.FARM).status()).isEqualTo(Status.PENDING);
	}

	@Test
	@DisplayName("식별번호에 해당하는 고객이 없으면 404이며 입금하지 않는다")
	void rejectsMissingCustomer() {
		when(customers.findForMemberLinkByIdentityHmac(IDENTITY_HMAC)).thenReturn(Optional.empty());

		assertHttpStatus(HttpStatus.NOT_FOUND);

		verifyNoInteractions(accounts, links, verifications, codeGenerator, codeCrypto, transferService);
	}

	@ParameterizedTest
	@ValueSource(strings = {"name", "nationality", "identity-type", "phone"})
	@DisplayName("회원 정보 중 하나라도 다르면 404이며 입금하지 않는다")
	void rejectsMismatchedCustomer(String field) {
		switch (field) {
			case "name" -> ReflectionTestUtils.setField(customer, "name", "다른 이름");
			case "nationality" -> ReflectionTestUtils.setField(customer, "nationalityType", NationalityType.FOREIGN);
			case "identity-type" ->
				ReflectionTestUtils.setField(customer, "identityType", IdentityType.FOREIGN_REGISTRATION_NUMBER);
			case "phone" -> ReflectionTestUtils.setField(customer, "phone", "01000000000");
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		stubCustomer();

		assertHttpStatus(HttpStatus.NOT_FOUND);

		verifyNoInteractions(accounts, links, verifications, codeGenerator, codeCrypto, transferService);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·해지 고객의 인증 시작은 403으로 거부한다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		ReflectionTestUtils.setField(customer, "status", status);
		stubCustomer();

		assertHttpStatus(HttpStatus.FORBIDDEN);

		verifyNoInteractions(accounts, links, verifications, transferService);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"CORPORATE", "SYSTEM"})
	@DisplayName("개인 고객이 아니면 인증 시작을 거부한다")
	void rejectsNonIndividualCustomer(CustomerType type) {
		ReflectionTestUtils.setField(customer, "customerType", type);
		stubCustomer();

		assertHttpStatus(HttpStatus.FORBIDDEN);

		verifyNoInteractions(accounts, links, verifications, transferService);
	}

	@Test
	@DisplayName("이미 다른 고객에게 연결된 외부 회원은 입금 전에 거부한다")
	void rejectsMemberLinkedToAnotherCustomer() {
		ExternalMemberLink otherLink = new ExternalMemberLink(999L, ServiceCode.FARM, "42", NOW.minusDays(1));

		stubCustomer();

		when(links.findByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.FARM, "42")).thenReturn(
			Optional.of(otherLink));

		assertHttpStatus(HttpStatus.CONFLICT);

		verifyNoInteractions(accounts, verifications, codeGenerator, codeCrypto, transferService);
	}

	@Test
	@DisplayName("같은 고객에게 이미 연결된 회원은 재인증할 수 있다")
	void allowsExistingLinkToSameCustomer() {
		ExternalMemberLink existingLink = new ExternalMemberLink(CUSTOMER_ID, ServiceCode.FARM, "42", NOW.minusDays(1));

		stubMatchedResources(ServiceCode.FARM, Optional.of(existingLink));
		stubPending(ServiceCode.FARM, Optional.empty());
		stubSuccessfulTransfer(ServiceCode.FARM);

		assertThat(start(ServiceCode.FARM).status()).isEqualTo(Status.PENDING);

		verify(links, never()).saveAndFlush(any(ExternalMemberLink.class));
	}

	@Test
	@DisplayName("회원 소유의 일치하는 계좌가 없으면 입금하지 않는다")
	void rejectsMissingOwnedAccount() {
		stubCustomer();

		when(links.findByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.FARM, "42")).thenReturn(
			Optional.empty());

		when(accounts.findTargetByBankCodeAndAccountNumberHmacAndCustomerId("020", ACCOUNT_HMAC,
			CUSTOMER_ID)).thenReturn(Optional.empty());

		assertHttpStatus(HttpStatus.NOT_FOUND);

		verifyNoInteractions(verifications, codeGenerator, codeCrypto, transferService);
	}

	@Test
	@DisplayName("유효한 대기 인증이 있으면 추가 입금 없이 409를 반환한다")
	void rejectsExistingPendingVerification() {
		OneWonVerification pending = existingVerification(NOW.minusMinutes(1), NOW.plusMinutes(4));

		stubMatchedResources(ServiceCode.FARM, Optional.empty());
		stubPending(ServiceCode.FARM, Optional.of(pending));

		assertHttpStatus(HttpStatus.CONFLICT);

		assertThat(pending.getStatus()).isEqualTo(Status.PENDING);
		verify(verifications, never()).saveAndFlush(any(OneWonVerification.class));
		verifyNoInteractions(codeGenerator, codeCrypto, transferService);
	}

	@Test
	@DisplayName("만료된 대기 인증을 종료한 뒤 새 인증을 생성한다")
	void replacesExpiredPendingVerification() {
		OneWonVerification expired = existingVerification(NOW.minusMinutes(10), NOW.minusMinutes(1));

		stubMatchedResources(ServiceCode.FARM, Optional.empty());
		stubPending(ServiceCode.FARM, Optional.of(expired));
		stubSuccessfulTransfer(ServiceCode.FARM);

		OneWonStartResponse response = start(ServiceCode.FARM);

		ArgumentCaptor<OneWonVerification> captor = ArgumentCaptor.forClass(OneWonVerification.class);

		verify(verifications, times(2)).saveAndFlush(captor.capture());

		assertThat(captor.getAllValues().getFirst()).isSameAs(expired);
		assertThat(expired.getStatus()).isEqualTo(Status.EXPIRED);

		OneWonVerification created = captor.getAllValues().getLast();

		assertThat(created.getStatus()).isEqualTo(Status.PENDING);
		assertThat(created.getVerificationRef()).isEqualTo(response.verificationRef());
		assertThat(created.getVerificationRef()).isNotEqualTo(expired.getVerificationRef());
	}

	@Test
	@DisplayName("1원 이체에 실패하면 새 인증 요청을 저장하지 않는다")
	void propagatesTransferFailure() {
		stubMatchedResources(ServiceCode.FARM, Optional.empty());
		stubPending(ServiceCode.FARM, Optional.empty());
		stubCode(ServiceCode.FARM);

		ResponseStatusException failure = new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "테스트 인증 재원 부족");

		when(transferService.transfer(eq(ClientService.FARM), anyString(), eq(CUSTOMER_ID), eq(ACCOUNT_ID),
			eq("원뱅킹000123"))).thenThrow(failure);

		assertThatThrownBy(() -> start(ServiceCode.FARM)).isSameAs(failure);

		verify(verifications, never()).saveAndFlush(any(OneWonVerification.class));
	}

	@Test
	@DisplayName("입금 후 인증 저장 실패를 상위 트랜잭션에 전달한다")
	void propagatesVerificationSaveFailure() {
		stubMatchedResources(ServiceCode.FARM, Optional.empty());
		stubPending(ServiceCode.FARM, Optional.empty());
		stubSuccessfulTransfer(ServiceCode.FARM);

		IllegalStateException failure = new IllegalStateException("테스트 인증 저장 실패");

		when(verifications.saveAndFlush(any(OneWonVerification.class))).thenThrow(failure);

		assertThatThrownBy(() -> start(ServiceCode.FARM)).isSameAs(failure);
	}

	private OneWonStartResponse start(ServiceCode serviceCode) {
		IdentityType identityType =
			request.nationalityType() == NationalityType.DOMESTIC ? IdentityType.RESIDENT_REGISTRATION_NUMBER :
				IdentityType.FOREIGN_REGISTRATION_NUMBER;

		return processor.start(REQUEST_ID, serviceCode, request, identityType, IDENTITY_HMAC, ACCOUNT_HMAC);
	}

	private void assertHttpStatus(HttpStatus expected) {
		assertThatThrownBy(() -> start(ServiceCode.FARM)).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(expected));
	}

	private OneWonVerification capturedVerification() {
		ArgumentCaptor<OneWonVerification> captor = ArgumentCaptor.forClass(OneWonVerification.class);

		verify(verifications).saveAndFlush(captor.capture());

		return captor.getValue();
	}

	private void stubCustomer() {
		when(customers.findForMemberLinkByIdentityHmac(IDENTITY_HMAC)).thenReturn(Optional.of(customer));
	}

	private void stubMatchedResources(ServiceCode serviceCode, Optional<ExternalMemberLink> existingLink) {
		stubCustomer();

		when(links.findByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(serviceCode, "42")).thenReturn(existingLink);

		when(accounts.findTargetByBankCodeAndAccountNumberHmacAndCustomerId("020", ACCOUNT_HMAC,
			CUSTOMER_ID)).thenReturn(Optional.of(new Target(ACCOUNT_ID)));
	}

	private void stubPending(ServiceCode serviceCode, Optional<OneWonVerification> pending) {
		when(verifications.findForCreationByClientServiceAndExternalMemberIdAndStatus(
			ClientService.valueOf(serviceCode.name()), "42", Status.PENDING)).thenReturn(pending);
	}

	private void stubCode(ServiceCode serviceCode) {
		when(codeGenerator.generate()).thenReturn(CODE);

		when(
			codeCrypto.fingerprint(anyString(), eq(ClientService.valueOf(serviceCode.name())), eq("42"), eq(ACCOUNT_ID),
				eq(CODE))).thenReturn(CODE_HMAC);
	}

	private void stubSuccessfulTransfer(ServiceCode serviceCode) {
		stubCode(serviceCode);

		when(transferService.transfer(eq(ClientService.valueOf(serviceCode.name())), anyString(), eq(CUSTOMER_ID),
			eq(ACCOUNT_ID), eq("원뱅킹000123"))).thenAnswer(invocation -> {
			String verificationRef = invocation.getArgument(1);

			BankTransaction transaction = BankTransaction.requestOneWonVerification(
				ClientService.valueOf(serviceCode.name()), verificationRef, 999L, ACCOUNT_ID, "원뱅킹000123", NOW);

			ReflectionTestUtils.setField(transaction, "id", TRANSACTION_ID);
			transaction.succeed(NOW);

			return transaction;
		});
	}

	private OneWonVerification existingVerification(LocalDateTime createdAt, LocalDateTime expiresAt) {
		return new OneWonVerification("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", 99L, ClientService.FARM, "42",
			CUSTOMER_ID, ACCOUNT_ID, 9999L, CODE_HMAC, 5, createdAt, expiresAt);
	}

	private record Target(Long id) implements TransferTarget {

		@Override
		public Long getId() {
			return id;
		}
	}
}