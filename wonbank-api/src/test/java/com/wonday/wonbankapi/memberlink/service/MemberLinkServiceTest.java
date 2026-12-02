package com.wonday.wonbankapi.memberlink.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.crypto.CustomerIdentityCrypto;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.IdentityType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.dto.MemberLinkRequest;
import com.wonday.wonbankapi.memberlink.dto.MemberLinkResponse;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.exception.OneWonVerificationRequiredException;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("보험 회원 연결과 농업 직접 연결 차단")
class MemberLinkServiceTest {

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private ExternalMemberLinkRepository links;

	private MemberLinkService service;

	@BeforeEach
	void setUp() {
		service = new MemberLinkService(customers, links, TestFixtures.identityCrypto(), TestFixtures.CLOCK);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0000000000000", "invalid"})
	@DisplayName("농업 직접 연결은 식별번호 처리와 고객 조회 전에 차단한다")
	void requiresOneWonVerificationForFarm(String identityNumber) {
		CustomerIdentityCrypto identityCrypto = mock(CustomerIdentityCrypto.class);

		MemberLinkService guardedService = new MemberLinkService(customers, links, identityCrypto, TestFixtures.CLOCK);

		MemberLinkRequest request = new MemberLinkRequest("42", "테스트 고객", NationalityType.DOMESTIC, "01012345678",
			identityNumber);

		assertThatThrownBy(() -> guardedService.link(ServiceCode.FARM, request)).isInstanceOf(
			OneWonVerificationRequiredException.class);

		verifyNoInteractions(customers, links, identityCrypto);
	}

	@ParameterizedTest
	@EnumSource(NationalityType.class)
	@DisplayName("보험 회원 정보가 일치하면 국적에 맞는 식별번호로 연결한다")
	void linksMatchedInsuranceCustomer(NationalityType nationalityType) {
		BankCustomer customer = TestFixtures.customer(1L);

		if (nationalityType == NationalityType.FOREIGN) {
			ReflectionTestUtils.setField(customer, "nationalityType", NationalityType.FOREIGN);
			ReflectionTestUtils.setField(customer, "identityType", IdentityType.FOREIGN_REGISTRATION_NUMBER);
		}

		String expectedHmac = nationalityType == NationalityType.DOMESTIC ? TestFixtures.IDENTITY_HMAC_V1 :
			TestFixtures.FOREIGN_IDENTITY_HMAC_V1;

		when(customers.findForMemberLinkByIdentityHmac(expectedHmac)).thenReturn(Optional.of(customer));

		when(links.findByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE, "42")).thenReturn(
			Optional.empty());

		when(links.saveAndFlush(any(ExternalMemberLink.class))).thenAnswer(invocation -> {
			ExternalMemberLink saved = invocation.getArgument(0);
			ReflectionTestUtils.setField(saved, "id", 10L);
			return saved;
		});

		MemberLinkRequest request = new MemberLinkRequest("42", " 테스트 고객 ", nationalityType, "01012345678",
			"000000-0000000");

		MemberLinkResponse response = service.link(ServiceCode.INSURANCE, request);

		ArgumentCaptor<ExternalMemberLink> captor = ArgumentCaptor.forClass(ExternalMemberLink.class);

		verify(links).saveAndFlush(captor.capture());

		ExternalMemberLink saved = captor.getValue();

		assertThat(saved.getCustomerId()).isEqualTo(1L);
		assertThat(saved.getServiceCode()).isEqualTo(ServiceCode.INSURANCE);
		assertThat(saved.getExternalMemberId()).isEqualTo("42");
		assertThat(saved.getLinkedAt()).isEqualTo(TestFixtures.nowUtc());

		assertThat(response.linkId()).isEqualTo(10L);
		assertThat(response.customerRef()).isEqualTo(customer.getCustomerRef());
	}

	@Test
	@DisplayName("보험의 동일 회원 재요청은 기존 연결과 연결 시각을 유지한다")
	void returnsExistingInsuranceLink() {
		stubCustomer(TestFixtures.customer(1L));

		ExternalMemberLink existing = new ExternalMemberLink(1L, ServiceCode.INSURANCE, "42",
			TestFixtures.nowUtc().minusDays(1));
		ReflectionTestUtils.setField(existing, "id", 9L);

		when(links.findByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE, "42")).thenReturn(
			Optional.of(existing));

		MemberLinkResponse response = service.link(ServiceCode.INSURANCE, request());

		assertThat(response.linkId()).isEqualTo(9L);
		assertThat(existing.getLinkedAt()).isEqualTo(TestFixtures.nowUtc().minusDays(1));

		verify(links, never()).saveAndFlush(any(ExternalMemberLink.class));
	}

	@Test
	@DisplayName("보험 외부 회원이 다른 고객에게 연결되어 있으면 409로 거부한다")
	void rejectsDifferentOwner() {
		stubCustomer(TestFixtures.customer(1L));

		ExternalMemberLink existing = new ExternalMemberLink(2L, ServiceCode.INSURANCE, "42", TestFixtures.nowUtc());

		when(links.findByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(ServiceCode.INSURANCE, "42")).thenReturn(
			Optional.of(existing));

		assertRejected(request(), HttpStatus.CONFLICT);

		assertThat(existing.getCustomerId()).isEqualTo(2L);
		verify(links, never()).saveAndFlush(any(ExternalMemberLink.class));
	}

	@Test
	@DisplayName("식별번호에 해당하는 고객이 없으면 보험 연결을 거부한다")
	void rejectsMissingCustomer() {
		when(customers.findForMemberLinkByIdentityHmac(TestFixtures.IDENTITY_HMAC_V1)).thenReturn(Optional.empty());

		assertRejected(request(), HttpStatus.NOT_FOUND);

		verifyNoInteractions(links);
	}

	@ParameterizedTest
	@MethodSource("mismatchedRequests")
	@DisplayName("회원 정보 중 하나라도 다르면 보험 연결을 거부한다")
	void rejectsMismatchedInformation(MemberLinkRequest request) {
		when(customers.findForMemberLinkByIdentityHmac(anyString())).thenAnswer(
			invocation -> TestFixtures.IDENTITY_HMAC_V1.equals(invocation.getArgument(0)) ?
				Optional.of(TestFixtures.customer(1L)) : Optional.empty());

		assertRejected(request, HttpStatus.NOT_FOUND);

		verifyNoInteractions(links);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·해지 고객은 정보가 일치해도 보험에 연결하지 않는다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		stubCustomer(TestFixtures.customer(1L, status, CustomerType.INDIVIDUAL));

		assertRejected(request(), HttpStatus.FORBIDDEN);

		verifyNoInteractions(links);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerType.class, names = {"CORPORATE", "SYSTEM"})
	@DisplayName("법인·시스템 고객은 보험 개인 회원 연결을 사용할 수 없다")
	void rejectsNonIndividualCustomer(CustomerType type) {
		stubCustomer(TestFixtures.customer(1L, CustomerStatus.ACTIVE, type));

		assertRejected(request(), HttpStatus.FORBIDDEN);

		verifyNoInteractions(links);
	}

	@Test
	@DisplayName("저장된 전화번호가 없는 고객은 보험 자동 연결 대상에서 제외한다")
	void rejectsMissingStoredPhone() {
		BankCustomer customer = TestFixtures.customer(1L);
		ReflectionTestUtils.setField(customer, "phone", null);
		stubCustomer(customer);

		assertRejected(request(), HttpStatus.NOT_FOUND);

		verifyNoInteractions(links);
	}

	private void stubCustomer(BankCustomer customer) {
		when(customers.findForMemberLinkByIdentityHmac(TestFixtures.IDENTITY_HMAC_V1)).thenReturn(
			Optional.of(customer));
	}

	private void assertRejected(MemberLinkRequest request, HttpStatus expected) {
		assertThatThrownBy(() -> service.link(ServiceCode.INSURANCE, request)).isInstanceOfSatisfying(
			ResponseStatusException.class, exception -> assertThat(exception.getStatusCode()).isEqualTo(expected));
	}

	private static MemberLinkRequest request() {
		return new MemberLinkRequest("42", " 테스트 고객 ", NationalityType.DOMESTIC, "01012345678", "000000-0000000");
	}

	private static Stream<MemberLinkRequest> mismatchedRequests() {
		return Stream.of(
			new MemberLinkRequest("42", "다른 고객", NationalityType.DOMESTIC, "01012345678", TestFixtures.IDENTITY_NUMBER),
			new MemberLinkRequest("42", "테스트 고객", NationalityType.FOREIGN, "01012345678", TestFixtures.IDENTITY_NUMBER),
			new MemberLinkRequest("42", "테스트 고객", NationalityType.DOMESTIC, "01011112222",
				TestFixtures.IDENTITY_NUMBER),
			new MemberLinkRequest("42", "테스트 고객", NationalityType.DOMESTIC, "01012345678", "0000000000001"));
	}
}