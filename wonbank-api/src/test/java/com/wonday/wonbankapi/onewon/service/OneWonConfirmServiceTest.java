package com.wonday.wonbankapi.onewon.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.onewon.crypto.OneWonCodeCrypto;
import com.wonday.wonbankapi.onewon.dto.OneWonConfirmRequest;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository;
import com.wonday.wonbankapi.onewon.repository.OneWonVerificationRepository.ConfirmationTarget;

@ExtendWith(MockitoExtension.class)
@DisplayName("1원 인증 확인 요청 서비스")
class OneWonConfirmServiceTest {

	private static final String VERIFICATION_REF =
		"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String REQUEST_KEY =
		"6f846e21-b992-4b61-a14b-63013775f683";

	private static final String CODE = "000123";
	private static final String CODE_HMAC = "a".repeat(64);

	private static final Long CUSTOMER_ID = 10L;
	private static final Long ACCOUNT_ID = 100L;
	private static final Long REQUEST_ID = 1000L;

	@Mock
	private OneWonVerificationRepository verifications;

	@Mock
	private OneWonCodeCrypto codeCrypto;

	@Mock
	private IdempotencyService idempotencyService;

	@Mock
	private OneWonConfirmProcessor processor;

	private OneWonConfirmService service;

	@BeforeEach
	void setUp() {
		service = new OneWonConfirmService(
			verifications,
			codeCrypto,
			idempotencyService,
			processor);
	}

	@ParameterizedTest
	@EnumSource(ServiceCode.class)
	@DisplayName("호출 서비스와 회원 범위로 조회하고 검증값을 Processor에 전달한다")
	void delegatesConfirmation(ServiceCode serviceCode) {
		ClientService clientService =
			ClientService.valueOf(serviceCode.name());

		IdempotencyResponse expected = new IdempotencyResponse(
			200, "{\"status\":\"VERIFIED\"}");

		stubTarget(serviceCode);
		stubCode(serviceCode, CODE, CODE_HMAC);
		stubExecution(clientService, CODE_HMAC);

		when(processor.confirm(
			serviceCode,
			VERIFICATION_REF,
			"42",
			CUSTOMER_ID,
			ACCOUNT_ID,
			CODE_HMAC))
			.thenReturn(expected);

		IdempotencyResponse result = confirm(
			serviceCode, VERIFICATION_REF, request());

		assertThat(result).isSameAs(expected);

		verify(verifications)
			.findTargetByVerificationRefAndClientServiceAndExternalMemberId(
				VERIFICATION_REF, clientService, "42");

		verify(codeCrypto).fingerprint(
			VERIFICATION_REF,
			clientService,
			"42",
			ACCOUNT_ID,
			CODE);

		verify(idempotencyService).execute(
			eq(clientService),
			eq(OneWonConfirmService.OPERATION),
			eq(REQUEST_KEY),
			eq(CODE_HMAC),
			any());

		verify(processor).confirm(
			serviceCode,
			VERIFICATION_REF,
			"42",
			CUSTOMER_ID,
			ACCOUNT_ID,
			CODE_HMAC);
	}

	@Test
	@DisplayName("대문자 UUID를 소문자로 정규화하여 조회하고 HMAC을 계산한다")
	void normalizesVerificationReference() {
		stubTarget(ServiceCode.FARM);
		stubCode(ServiceCode.FARM, CODE, CODE_HMAC);

		stubCachedResponse(
			CODE_HMAC,
			new IdempotencyResponse(200, "{\"status\":\"VERIFIED\"}"));

		confirm(
			ServiceCode.FARM,
			"AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA",
			request());

		verify(verifications)
			.findTargetByVerificationRefAndClientServiceAndExternalMemberId(
				VERIFICATION_REF, ClientService.FARM, "42");

		verify(codeCrypto).fingerprint(
			VERIFICATION_REF,
			ClientService.FARM,
			"42",
			ACCOUNT_ID,
			CODE);
	}

	@Test
	@DisplayName("기존 응답이 있으면 Processor를 다시 실행하지 않는다")
	void replaysWithoutProcessing() {
		IdempotencyResponse cached = new IdempotencyResponse(
			403,
			"{\"code\":\"INVALID_VERIFICATION_CODE\",\"remainingAttempts\":4}");

		stubTarget(ServiceCode.FARM);
		stubCode(ServiceCode.FARM, CODE, CODE_HMAC);
		stubCachedResponse(CODE_HMAC, cached);

		IdempotencyResponse result = confirm(
			ServiceCode.FARM, VERIFICATION_REF, request());

		assertThat(result).isSameAs(cached);
		verifyNoInteractions(processor);
	}

	@Test
	@DisplayName("입력 번호의 HMAC을 요청 지문으로 전달한다")
	void usesSubmittedCodeHmacAsFingerprint() {
		String changedCode = "000124";
		String changedHmac = "b".repeat(64);

		OneWonConfirmRequest changedRequest =
			new OneWonConfirmRequest("42", changedCode);

		stubTarget(ServiceCode.FARM);
		stubCode(ServiceCode.FARM, changedCode, changedHmac);
		stubCachedResponse(
			changedHmac,
			new IdempotencyResponse(403, "{\"code\":\"INVALID_VERIFICATION_CODE\"}"));

		confirm(ServiceCode.FARM, VERIFICATION_REF, changedRequest);

		verify(idempotencyService).execute(
			eq(ClientService.FARM),
			eq(OneWonConfirmService.OPERATION),
			eq(REQUEST_KEY),
			eq(changedHmac),
			any());
	}

	@Test
	@DisplayName("해당 서비스·회원의 인증 요청이 없으면 404이다")
	void rejectsMissingOwnedVerification() {
		when(verifications
			.findTargetByVerificationRefAndClientServiceAndExternalMemberId(
				VERIFICATION_REF, ClientService.FARM, "42"))
			.thenReturn(Optional.empty());

		assertThatThrownBy(() -> confirm(
			ServiceCode.FARM, VERIFICATION_REF, request()))
			.isInstanceOfSatisfying(
				ResponseStatusException.class,
				exception -> assertThat(exception.getStatusCode())
					.isEqualTo(HttpStatus.NOT_FOUND));

		verifyNoInteractions(codeCrypto, idempotencyService, processor);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {
		"invalid",
		"1-1-1-1-1",
		" aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
		"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa "
	})
	@DisplayName("잘못된 인증 참조값은 DB 조회 전에 400으로 거부한다")
	void rejectsInvalidReference(String reference) {
		assertThatThrownBy(() -> confirm(
			ServiceCode.FARM, reference, request()))
			.isInstanceOfSatisfying(
				ResponseStatusException.class,
				exception -> assertThat(exception.getStatusCode())
					.isEqualTo(HttpStatus.BAD_REQUEST));

		verifyNoInteractions(
			verifications, codeCrypto, idempotencyService, processor);
	}

	@Test
	@DisplayName("인증번호 형식 검증에 실패하면 중복 처리를 시작하지 않는다")
	void stopsWhenCodeValidationFails() {
		OneWonConfirmRequest invalidRequest =
			new OneWonConfirmRequest("42", "invalid");

		IllegalArgumentException failure =
			new IllegalArgumentException("잘못된 인증번호 형식");

		stubTarget(ServiceCode.FARM);

		when(codeCrypto.fingerprint(
			VERIFICATION_REF,
			ClientService.FARM,
			"42",
			ACCOUNT_ID,
			"invalid"))
			.thenThrow(failure);

		assertThatThrownBy(() -> confirm(
			ServiceCode.FARM, VERIFICATION_REF, invalidRequest))
			.isSameAs(failure);

		verifyNoInteractions(idempotencyService, processor);
	}

	@Test
	@DisplayName("요청 키 충돌은 Processor 실행 없이 그대로 전달한다")
	void propagatesIdempotencyConflict() {
		stubTarget(ServiceCode.FARM);
		stubCode(ServiceCode.FARM, CODE, CODE_HMAC);

		ResponseStatusException conflict = new ResponseStatusException(
			HttpStatus.CONFLICT, "같은 요청 키에 다른 내용");

		when(idempotencyService.execute(
			eq(ClientService.FARM),
			eq(OneWonConfirmService.OPERATION),
			eq(REQUEST_KEY),
			eq(CODE_HMAC),
			any()))
			.thenThrow(conflict);

		assertThatThrownBy(() -> confirm(
			ServiceCode.FARM, VERIFICATION_REF, request()))
			.isSameAs(conflict);

		verifyNoInteractions(processor);
	}

	@Test
	@DisplayName("Processor에서 발생한 예외를 숨기지 않고 전달한다")
	void propagatesProcessorFailure() {
		stubTarget(ServiceCode.FARM);
		stubCode(ServiceCode.FARM, CODE, CODE_HMAC);
		stubExecution(ClientService.FARM, CODE_HMAC);

		IllegalStateException failure =
			new IllegalStateException("테스트 인증 처리 실패");

		when(processor.confirm(
			ServiceCode.FARM,
			VERIFICATION_REF,
			"42",
			CUSTOMER_ID,
			ACCOUNT_ID,
			CODE_HMAC))
			.thenThrow(failure);

		assertThatThrownBy(() -> confirm(
			ServiceCode.FARM, VERIFICATION_REF, request()))
			.isSameAs(failure);
	}

	@Test
	@DisplayName("호출 서비스와 요청 객체는 필수다")
	void requiresServiceAndRequest() {
		assertThatThrownBy(() -> confirm(
			null, VERIFICATION_REF, request()))
			.isInstanceOf(NullPointerException.class);

		assertThatThrownBy(() -> confirm(
			ServiceCode.FARM, VERIFICATION_REF, null))
			.isInstanceOf(NullPointerException.class);

		verifyNoInteractions(
			verifications, codeCrypto, idempotencyService, processor);
	}

	private IdempotencyResponse confirm(
		ServiceCode serviceCode,
		String verificationRef,
		OneWonConfirmRequest request
	) {
		return service.confirm(
			serviceCode,
			verificationRef,
			REQUEST_KEY,
			request);
	}

	private void stubTarget(ServiceCode serviceCode) {
		when(verifications
			.findTargetByVerificationRefAndClientServiceAndExternalMemberId(
				VERIFICATION_REF,
				ClientService.valueOf(serviceCode.name()),
				"42"))
			.thenReturn(Optional.of(
				new Target(CUSTOMER_ID, ACCOUNT_ID)));
	}

	private void stubCode(
		ServiceCode serviceCode,
		String code,
		String hmac
	) {
		when(codeCrypto.fingerprint(
			VERIFICATION_REF,
			ClientService.valueOf(serviceCode.name()),
			"42",
			ACCOUNT_ID,
			code))
			.thenReturn(hmac);
	}

	private void stubCachedResponse(
		String fingerprint,
		IdempotencyResponse response
	) {
		when(idempotencyService.execute(
			eq(ClientService.FARM),
			eq(OneWonConfirmService.OPERATION),
			eq(REQUEST_KEY),
			eq(fingerprint),
			any()))
			.thenReturn(response);
	}

	private void stubExecution(
		ClientService clientService,
		String fingerprint
	) {
		when(idempotencyService.execute(
			eq(clientService),
			eq(OneWonConfirmService.OPERATION),
			eq(REQUEST_KEY),
			eq(fingerprint),
			any()))
			.thenAnswer(invocation -> {
				Function<Long, IdempotencyResponse> action =
					invocation.getArgument(4);

				return action.apply(REQUEST_ID);
			});
	}

	private OneWonConfirmRequest request() {
		return new OneWonConfirmRequest("42", CODE);
	}

	private record Target(
		Long customerId,
		Long accountId
	) implements ConfirmationTarget {

		@Override
		public Long getCustomerId() {
			return customerId;
		}

		@Override
		public Long getAccountId() {
			return accountId;
		}
	}
}