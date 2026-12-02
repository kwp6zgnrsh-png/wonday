package com.wonday.wonbankapi.customer.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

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
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.crypto.CustomerIdentityCrypto;
import com.wonday.wonbankapi.customer.dto.SignupRequest;
import com.wonday.wonbankapi.customer.dto.SignupResponse;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.IdentityType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.customer.exception.IdentityAlreadyRegisteredException;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.support.TestFixtures;

@ExtendWith(MockitoExtension.class)
@DisplayName("고객 회원가입 서비스 단위 테스트")
class CustomerSignupServiceTest {

	private static final String PHONE = "01012345678";

	@Mock
	private BankCustomerRepository customers;

	private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
	private final CustomerIdentityCrypto identityCrypto = TestFixtures.identityCrypto();

	private CustomerSignupService service;

	@BeforeEach
	void setUp() {
		service = new CustomerSignupService(customers, encoder, TestFixtures.CLOCK, identityCrypto);
	}

	@ParameterizedTest
	@EnumSource(NationalityType.class)
	@DisplayName("비밀번호·식별번호를 안전하게 저장하고 필수 전화번호를 유지한다")
	void signsUpWithHashedPasswordAndIdentityType(NationalityType nationality) {
		when(customers.saveAndFlush(any(BankCustomer.class))).thenAnswer(invocation -> invocation.getArgument(0));

		SignupRequest request = new SignupRequest("testuser", "TestPassword123!", "  홍길동  ", PHONE, nationality,
			TestFixtures.IDENTITY_NUMBER);

		SignupResponse response = service.signup(request);

		ArgumentCaptor<BankCustomer> captor = ArgumentCaptor.forClass(BankCustomer.class);

		verify(customers).saveAndFlush(captor.capture());

		BankCustomer saved = captor.getValue();

		assertThat(saved.passwordHash()).isNotEqualTo(request.password());
		assertThat(encoder.matches(request.password(), saved.passwordHash())).isTrue();

		assertThat(saved.getPhone()).isEqualTo(PHONE);
		assertThat(saved.getIdentityType()).isEqualTo(
			nationality == NationalityType.DOMESTIC ? IdentityType.RESIDENT_REGISTRATION_NUMBER :
				IdentityType.FOREIGN_REGISTRATION_NUMBER);

		assertThat(response.name()).isEqualTo("홍길동");
		assertThat(response.customerRef()).isNotBlank();
		assertThat(saved.hasRegisteredIdentity()).isTrue();

		assertThat(ReflectionTestUtils.getField(saved, "identityCiphertext")).asString()
			.startsWith("v1:")
			.doesNotContain(TestFixtures.IDENTITY_NUMBER);

		assertThat(ReflectionTestUtils.getField(saved, "identityHmac")).isEqualTo(
			nationality == NationalityType.DOMESTIC ? TestFixtures.IDENTITY_HMAC_V1 :
				TestFixtures.FOREIGN_IDENTITY_HMAC_V1);

		assertThat(ReflectionTestUtils.getField(saved, "createdAt")).isEqualTo(TestFixtures.nowUtc());
		assertThat(ReflectionTestUtils.getField(saved, "updatedAt")).isEqualTo(TestFixtures.nowUtc());
	}

	@Test
	@DisplayName("이미 사용 중인 로그인 ID는 409이며 저장하지 않는다")
	void rejectsDuplicateLoginId() {
		when(customers.existsByLoginId("testuser")).thenReturn(true);

		assertThatThrownBy(() -> service.signup(request("TestPassword123!"))).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));

		verify(customers, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("UTF-8 기준 72바이트를 초과한 비밀번호는 거부한다")
	void rejectsPasswordOverByteLimit() {
		assertThatThrownBy(() -> service.signup(request("가".repeat(25)))).isInstanceOfSatisfying(
			ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

		verifyNoInteractions(customers);
	}

	@Test
	@DisplayName("UTF-8 기준 정확히 72바이트인 비밀번호는 가입할 수 있다")
	void acceptsPasswordAtByteLimit() {
		when(customers.saveAndFlush(any(BankCustomer.class))).thenAnswer(invocation -> invocation.getArgument(0));

		assertThatCode(() -> service.signup(request("가".repeat(24)))).doesNotThrowAnyException();
	}

	@Test
	@DisplayName("이미 등록된 식별번호는 중복 예외를 반환하고 저장하지 않는다")
	void rejectsDuplicateIdentity() {
		when(customers.existsByIdentityHmac(TestFixtures.IDENTITY_HMAC_V1)).thenReturn(true);

		assertThatThrownBy(() -> service.signup(request("TestPassword123!"))).isInstanceOf(
			IdentityAlreadyRegisteredException.class);

		verify(customers, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("직접 호출에서도 잘못된 식별번호 형식은 400으로 변환한다")
	void rejectsInvalidIdentity() {
		SignupRequest request = new SignupRequest("testuser", "TestPassword123!", "홍길동", PHONE,
			NationalityType.DOMESTIC, "invalid");

		assertThatThrownBy(() -> service.signup(request)).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));

		verify(customers, never()).saveAndFlush(any());
	}

	private SignupRequest request(String password) {
		return new SignupRequest("testuser", password, "홍길동", PHONE, NationalityType.DOMESTIC,
			TestFixtures.IDENTITY_NUMBER);
	}
}