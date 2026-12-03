package com.wonday.wonbankapi.onewon.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.function.Function;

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

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.customer.crypto.CustomerIdentityCrypto;
import com.wonday.wonbankapi.customer.entity.BankCustomer.IdentityType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.NationalityType;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.onewon.dto.OneWonStartRequest;
import com.wonday.wonbankapi.onewon.dto.OneWonStartResponse;
import com.wonday.wonbankapi.onewon.entity.OneWonVerification.Status;
import com.wonday.wonbankapi.support.TestFixtures;

import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
@DisplayName("1원 인증 시작 요청 서비스")
class OneWonStartServiceTest {

	private static final Long REQUEST_ID = 1L;

	private static final String REQUEST_KEY = "6f846e21-b992-4b61-a14b-63013775f683";
	private static final String VERIFICATION_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String IDENTITY_HMAC = "a".repeat(64);
	private static final String ACCOUNT_HMAC = "b".repeat(64);

	// 합성 HMAC 입력을 사용하여 Python hashlib.sha256으로 독립 계산했다.
	private static final String EXPECTED_V1 = "fd4df3f59bc007b3d52b627031663a66671a5215ef4e9e2bd18e662883fa086e";

	@Mock
	private CustomerIdentityCrypto identityCrypto;

	@Mock
	private AccountNumberCrypto accountCrypto;

	@Mock
	private IdempotencyService idempotencyService;

	@Mock
	private OneWonStartProcessor processor;

	@Mock
	private ObjectMapper objectMapper;

	private OneWonStartService service;

	@BeforeEach
	void setUp() {
		service = new OneWonStartService(identityCrypto, accountCrypto, idempotencyService, processor, objectMapper);
	}

	@ParameterizedTest
	@EnumSource(ServiceCode.class)
	@DisplayName("호출 서비스와 검증값을 전달하고 시작 결과를 201 응답으로 저장한다")
	void delegatesCreation(ServiceCode serviceCode) {
		OneWonStartRequest request = request();
		ClientService clientService = ClientService.valueOf(serviceCode.name());

		OneWonStartResponse response = response();
		String json = "{\"status\":\"PENDING\"}";

		stubCrypto(request, IDENTITY_HMAC, ACCOUNT_HMAC);
		stubExecution(clientService);

		when(processor.start(REQUEST_ID, serviceCode, request, IdentityType.RESIDENT_REGISTRATION_NUMBER, IDENTITY_HMAC,
			ACCOUNT_HMAC)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenReturn(json);

		IdempotencyResponse result = service.start(serviceCode, REQUEST_KEY, request);

		assertThat(result).isEqualTo(new IdempotencyResponse(201, json));

		verify(processor).start(REQUEST_ID, serviceCode, request, IdentityType.RESIDENT_REGISTRATION_NUMBER,
			IDENTITY_HMAC, ACCOUNT_HMAC);
	}

	@Test
	@DisplayName("시작 요청의 v1 지문이 독립 계산한 고정 기댓값과 일치한다")
	void matchesFixedV1Fingerprint() {
		String fingerprint = captureFingerprint(ServiceCode.FARM, request(), IDENTITY_HMAC, ACCOUNT_HMAC);

		assertThat(fingerprint).isEqualTo(EXPECTED_V1);
	}

	@Test
	@DisplayName("이름의 앞뒤 공백과 번호의 하이픈 차이는 동일 요청으로 취급한다")
	void normalizesFormatting() {
		OneWonStartRequest formatted = new OneWonStartRequest("42", "  테스트 고객  ", NationalityType.DOMESTIC,
			"01012345678", "000000-0000000", "020", "1002-123-456789");

		String fingerprint = captureFingerprint(ServiceCode.FARM, formatted, IDENTITY_HMAC, ACCOUNT_HMAC);

		assertThat(fingerprint).isEqualTo(EXPECTED_V1);

		verify(identityCrypto).fingerprint(IdentityType.RESIDENT_REGISTRATION_NUMBER, "000000-0000000");

		verify(accountCrypto).fingerprint("020", "1002123456789");
	}

	@Test
	@DisplayName("호출 서비스가 다르면 요청 지문이 달라진다")
	void distinguishesService() {
		String fingerprint = captureFingerprint(ServiceCode.INSURANCE, request(), IDENTITY_HMAC, ACCOUNT_HMAC);

		assertThat(fingerprint).isNotEqualTo(EXPECTED_V1);
	}

	@ParameterizedTest
	@ValueSource(strings = {"member", "name", "nationality", "phone", "bank", "identity", "account"})
	@DisplayName("회원 정보 또는 인증 대상이 달라지면 요청 지문이 달라진다")
	void distinguishesChangedRequest(String field) {
		OneWonStartRequest changed = new OneWonStartRequest(field.equals("member") ? "43" : "42",
			field.equals("name") ? "다른 고객" : "테스트 고객",
			field.equals("nationality") ? NationalityType.FOREIGN : NationalityType.DOMESTIC,
			field.equals("phone") ? "01099999999" : "01012345678",
			field.equals("identity") ? "0000000000001" : "0000000000000", field.equals("bank") ? "088" : "020",
			field.equals("account") ? "1002987654321" : "1002123456789");

		String identityHmac = field.equals("identity") || field.equals("nationality") ? "c".repeat(64) : IDENTITY_HMAC;

		String accountHmac = field.equals("account") || field.equals("bank") ? "d".repeat(64) : ACCOUNT_HMAC;

		String fingerprint = captureFingerprint(ServiceCode.FARM, changed, identityHmac, accountHmac);

		assertThat(fingerprint).isNotEqualTo(EXPECTED_V1);
	}

	@Test
	@DisplayName("외국인 요청은 외국인등록번호 유형으로 검증값을 계산한다")
	void usesForeignIdentityType() {
		OneWonStartRequest foreign = new OneWonStartRequest("42", "테스트 고객", NationalityType.FOREIGN, "01012345678",
			"0000000000000", "020", "1002123456789");

		captureFingerprint(ServiceCode.FARM, foreign, IDENTITY_HMAC, ACCOUNT_HMAC);

		verify(identityCrypto).fingerprint(IdentityType.FOREIGN_REGISTRATION_NUMBER, foreign.identityNumber());
	}

	@Test
	@DisplayName("기존 응답을 재사용할 때 인증 생성과 직렬화를 다시 실행하지 않는다")
	void replaysWithoutCreatingVerification() {
		OneWonStartRequest request = request();
		IdempotencyResponse cached = new IdempotencyResponse(201, "{\"status\":\"PENDING\"}");

		stubCrypto(request, IDENTITY_HMAC, ACCOUNT_HMAC);

		when(idempotencyService.execute(eq(ClientService.FARM), eq(OneWonStartService.OPERATION), eq(REQUEST_KEY),
			eq(EXPECTED_V1), any())).thenReturn(cached);

		IdempotencyResponse result = service.start(ServiceCode.FARM, REQUEST_KEY, request);

		assertThat(result).isSameAs(cached);
		verifyNoInteractions(processor, objectMapper);
	}

	@Test
	@DisplayName("인증 생성 중 발생한 예외를 숨기지 않고 전달한다")
	void propagatesProcessorFailure() {
		OneWonStartRequest request = request();
		IllegalStateException failure = new IllegalStateException("테스트 인증 생성 실패");

		stubCrypto(request, IDENTITY_HMAC, ACCOUNT_HMAC);
		stubExecution(ClientService.FARM);

		when(processor.start(REQUEST_ID, ServiceCode.FARM, request, IdentityType.RESIDENT_REGISTRATION_NUMBER,
			IDENTITY_HMAC, ACCOUNT_HMAC)).thenThrow(failure);

		assertThatThrownBy(() -> service.start(ServiceCode.FARM, REQUEST_KEY, request)).isSameAs(failure);

		verifyNoInteractions(objectMapper);
	}

	@Test
	@DisplayName("응답 직렬화 실패를 상위 트랜잭션에 전달한다")
	void propagatesSerializationFailure() {
		OneWonStartRequest request = request();
		OneWonStartResponse response = response();

		IllegalStateException failure = new IllegalStateException("테스트 직렬화 실패");

		stubCrypto(request, IDENTITY_HMAC, ACCOUNT_HMAC);
		stubExecution(ClientService.FARM);

		when(processor.start(REQUEST_ID, ServiceCode.FARM, request, IdentityType.RESIDENT_REGISTRATION_NUMBER,
			IDENTITY_HMAC, ACCOUNT_HMAC)).thenReturn(response);

		when(objectMapper.writeValueAsString(response)).thenThrow(failure);

		assertThatThrownBy(() -> service.start(ServiceCode.FARM, REQUEST_KEY, request)).isSameAs(failure);
	}

	@Test
	@DisplayName("호출 서비스와 요청 객체는 필수다")
	void requiresServiceAndRequest() {
		assertThatThrownBy(() -> service.start(null, REQUEST_KEY, request())).isInstanceOf(NullPointerException.class);

		assertThatThrownBy(() -> service.start(ServiceCode.FARM, REQUEST_KEY, null)).isInstanceOf(
			NullPointerException.class);

		verifyNoInteractions(identityCrypto, accountCrypto, idempotencyService, processor, objectMapper);
	}

	private String captureFingerprint(ServiceCode serviceCode, OneWonStartRequest request, String identityHmac,
		String accountHmac) {
		ClientService clientService = ClientService.valueOf(serviceCode.name());

		stubCrypto(request, identityHmac, accountHmac);

		when(idempotencyService.execute(eq(clientService), eq(OneWonStartService.OPERATION), eq(REQUEST_KEY),
			anyString(), any())).thenReturn(new IdempotencyResponse(201, "{}"));

		service.start(serviceCode, REQUEST_KEY, request);

		ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);

		verify(idempotencyService).execute(eq(clientService), eq(OneWonStartService.OPERATION), eq(REQUEST_KEY),
			captor.capture(), any());

		return captor.getValue();
	}

	private void stubCrypto(OneWonStartRequest request, String identityHmac, String accountHmac) {
		IdentityType identityType =
			request.nationalityType() == NationalityType.DOMESTIC ? IdentityType.RESIDENT_REGISTRATION_NUMBER :
				IdentityType.FOREIGN_REGISTRATION_NUMBER;

		when(identityCrypto.fingerprint(identityType, request.identityNumber())).thenReturn(identityHmac);

		when(accountCrypto.fingerprint(request.bankCode(), request.accountNumber().replace("-", ""))).thenReturn(
			accountHmac);
	}

	private void stubExecution(ClientService clientService) {
		when(idempotencyService.execute(eq(clientService), eq(OneWonStartService.OPERATION), eq(REQUEST_KEY),
			anyString(), any())).thenAnswer(invocation -> {
			Function<Long, IdempotencyResponse> action = invocation.getArgument(4);

			return action.apply(REQUEST_ID);
		});
	}

	private OneWonStartRequest request() {
		return new OneWonStartRequest("42", "테스트 고객", NationalityType.DOMESTIC, "01012345678", "0000000000000", "020",
			"1002123456789");
	}

	private OneWonStartResponse response() {
		OffsetDateTime createdAt = TestFixtures.nowUtc()
			.atOffset(ZoneOffset.UTC)
			.withOffsetSameInstant(ZoneOffset.ofHours(9));

		return new OneWonStartResponse(VERIFICATION_REF, Status.PENDING, createdAt, createdAt.plusMinutes(5));
	}
}