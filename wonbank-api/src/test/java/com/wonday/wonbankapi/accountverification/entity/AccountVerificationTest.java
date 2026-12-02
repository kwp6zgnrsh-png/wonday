package com.wonday.wonbankapi.accountverification.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.accountverification.entity.AccountVerification.Result;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;

@DisplayName("계좌 확인 결과 기록")
class AccountVerificationTest {

	private static final Long REQUEST_ID = 1L;
	private static final Long GRANT_ID = 10L;
	private static final Long ACCOUNT_ID = 100L;
	private static final String BANK_CODE = "020";

	private static final LocalDateTime CHECKED_AT = LocalDateTime.of(2026, 12, 2, 0, 0, 0, 123456789);

	private static final LocalDateTime EXPECTED_CHECKED_AT = LocalDateTime.of(2026, 12, 2, 0, 0, 0, 123456000);

	@ParameterizedTest
	@EnumSource(ClientService.class)
	@DisplayName("계좌 확인 성공 시 요청·동의·계좌 정보를 저장한다")
	void createsVerifiedResult(ClientService clientService) {
		AccountVerification verification = AccountVerification.verified(REQUEST_ID, clientService, GRANT_ID, ACCOUNT_ID,
			BANK_CODE, CHECKED_AT);

		assertThat(verification.getRequestId()).isEqualTo(REQUEST_ID);
		assertThat(verification.getClientService()).isEqualTo(clientService);
		assertThat(verification.getGrantId()).isEqualTo(GRANT_ID);
		assertThat(verification.getAccountId()).isEqualTo(ACCOUNT_ID);
		assertThat(verification.getBankCode()).isEqualTo(BANK_CODE);
		assertThat(verification.getResult()).isEqualTo(Result.VERIFIED);
		assertThat(verification.getFailureCode()).isNull();
		assertThat(verification.getCheckedAt()).isEqualTo(EXPECTED_CHECKED_AT);

		String reference = verification.getVerificationRef();

		assertThat(reference).hasSize(36);
		assertThat(UUID.fromString(reference).toString()).isEqualTo(reference);
	}

	@ParameterizedTest
	@EnumSource(value = Result.class, names = {"NOT_FOUND", "OWNER_MISMATCH", "INACTIVE", "NOT_AUTHORIZED",
		"UNAVAILABLE"})
	@DisplayName("거절 결과에는 실패 코드를 저장하고 계좌·동의 정보는 남기지 않는다")
	void createsRejectedResult(Result result) {
		AccountVerification verification = AccountVerification.rejected(REQUEST_ID, ClientService.FARM, result,
			"TEST_FAILURE", CHECKED_AT);

		assertThat(verification.getRequestId()).isEqualTo(REQUEST_ID);
		assertThat(verification.getClientService()).isEqualTo(ClientService.FARM);
		assertThat(verification.getResult()).isEqualTo(result);
		assertThat(verification.getFailureCode()).isEqualTo("TEST_FAILURE");
		assertThat(verification.getGrantId()).isNull();
		assertThat(verification.getAccountId()).isNull();
		assertThat(verification.getBankCode()).isNull();
		assertThat(verification.getCheckedAt()).isEqualTo(EXPECTED_CHECKED_AT);
	}

	@ParameterizedTest
	@EnumSource(value = Result.class, names = {"NOT_FOUND", "OWNER_MISMATCH", "INACTIVE", "NOT_AUTHORIZED"})
	@DisplayName("처리 불가를 제외한 거절 결과는 실패 코드 없이 기록할 수 있다")
	void acceptsOptionalFailureCode(Result result) {
		AccountVerification verification = AccountVerification.rejected(REQUEST_ID, ClientService.INSURANCE, result,
			null, CHECKED_AT);

		assertThat(verification.getResult()).isEqualTo(result);
		assertThat(verification.getFailureCode()).isNull();
	}

	@Test
	@DisplayName("처리 불가 결과에는 실패 코드가 필요하다")
	void requiresFailureCodeForUnavailableResult() {
		assertThatThrownBy(() -> AccountVerification.rejected(REQUEST_ID, ClientService.FARM, Result.UNAVAILABLE, null,
			CHECKED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("거절 생성 메서드로 성공 결과를 생성할 수 없다")
	void rejectsVerifiedResultThroughRejectedFactory() {
		assertThatThrownBy(() -> AccountVerification.rejected(REQUEST_ID, ClientService.FARM, Result.VERIFIED, null,
			CHECKED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0, -1})
	@DisplayName("요청 기록 ID는 필수이며 양수여야 한다")
	void rejectsInvalidRequestId(Long requestId) {
		assertThatThrownBy(
			() -> AccountVerification.verified(requestId, ClientService.FARM, GRANT_ID, ACCOUNT_ID, BANK_CODE,
				CHECKED_AT)).isInstanceOf(IllegalArgumentException.class);

		assertThatThrownBy(
			() -> AccountVerification.rejected(requestId, ClientService.FARM, Result.NOT_AUTHORIZED, null,
				CHECKED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0, -1})
	@DisplayName("성공 결과에는 양수인 동의 ID가 필요하다")
	void rejectsInvalidGrantId(Long grantId) {
		assertThatThrownBy(
			() -> AccountVerification.verified(REQUEST_ID, ClientService.FARM, grantId, ACCOUNT_ID, BANK_CODE,
				CHECKED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0, -1})
	@DisplayName("성공 결과에는 양수인 계좌 ID가 필요하다")
	void rejectsInvalidAccountId(Long accountId) {
		assertThatThrownBy(
			() -> AccountVerification.verified(REQUEST_ID, ClientService.FARM, GRANT_ID, accountId, BANK_CODE,
				CHECKED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"02", "0200", "ABC", " 020", "020 "})
	@DisplayName("성공 결과의 은행 코드는 숫자 3자리여야 한다")
	void rejectsInvalidBankCode(String bankCode) {
		assertThatThrownBy(
			() -> AccountVerification.verified(REQUEST_ID, ClientService.FARM, GRANT_ID, ACCOUNT_ID, bankCode,
				CHECKED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"", " ", "INVALID CODE", "실패코드", "\n"})
	@DisplayName("실패 코드는 공백 없는 ASCII 문자여야 한다")
	void rejectsInvalidFailureCode(String failureCode) {
		assertThatThrownBy(
			() -> AccountVerification.rejected(REQUEST_ID, ClientService.FARM, Result.NOT_AUTHORIZED, failureCode,
				CHECKED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("실패 코드 64자를 허용하고 65자는 거부한다")
	void validatesFailureCodeLength() {
		AccountVerification verification = AccountVerification.rejected(REQUEST_ID, ClientService.FARM,
			Result.UNAVAILABLE, "A".repeat(64), CHECKED_AT);

		assertThat(verification.getFailureCode()).hasSize(64);

		assertThatThrownBy(
			() -> AccountVerification.rejected(REQUEST_ID, ClientService.FARM, Result.UNAVAILABLE, "A".repeat(65),
				CHECKED_AT)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("요청 서비스가 없으면 성공·거절 결과를 생성할 수 없다")
	void rejectsMissingClientService() {
		assertThatThrownBy(() -> AccountVerification.verified(REQUEST_ID, null, GRANT_ID, ACCOUNT_ID, BANK_CODE,
			CHECKED_AT)).isInstanceOf(NullPointerException.class);

		assertThatThrownBy(
			() -> AccountVerification.rejected(REQUEST_ID, null, Result.NOT_FOUND, null, CHECKED_AT)).isInstanceOf(
			NullPointerException.class);
	}

	@Test
	@DisplayName("확인 결과가 없으면 거절 기록을 생성할 수 없다")
	void rejectsMissingResult() {
		assertThatThrownBy(
			() -> AccountVerification.rejected(REQUEST_ID, ClientService.FARM, null, null, CHECKED_AT)).isInstanceOf(
			NullPointerException.class);
	}

	@Test
	@DisplayName("확인 시각이 없으면 성공·거절 결과를 생성할 수 없다")
	void rejectsMissingCheckedAt() {
		assertThatThrownBy(
			() -> AccountVerification.verified(REQUEST_ID, ClientService.FARM, GRANT_ID, ACCOUNT_ID, BANK_CODE,
				null)).isInstanceOf(NullPointerException.class);

		assertThatThrownBy(() -> AccountVerification.rejected(REQUEST_ID, ClientService.FARM, Result.NOT_FOUND, null,
			null)).isInstanceOf(NullPointerException.class);
	}
}