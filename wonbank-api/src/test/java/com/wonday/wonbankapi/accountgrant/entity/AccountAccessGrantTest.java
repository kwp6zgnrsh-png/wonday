package com.wonday.wonbankapi.accountgrant.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;

@DisplayName("계좌 사용 동의 유효기간 및 철회 단위 테스트")
class AccountAccessGrantTest {

	private static final LocalDateTime GRANTED_AT = LocalDateTime.of(2026, 12, 2, 0, 0);

	@ParameterizedTest
	@CsvSource({"-1, false", "0, true", "3599, true", "3600, false", "3601, false"})
	@DisplayName("동의 시작 시각부터 만료 직전까지만 사용할 수 있다")
	void checksValidityWindow(long secondsAfterGrant, boolean expected) {
		AccountAccessGrant grant = grant(GRANTED_AT.plusHours(1));

		assertThat(grant.isUsableAt(GRANTED_AT.plusSeconds(secondsAfterGrant))).isEqualTo(expected);
	}

	@Test
	@DisplayName("만료 시각이 없으면 철회 전까지 사용할 수 있다")
	void supportsNoExpiry() {
		AccountAccessGrant grant = grant(null);

		assertThat(grant.isUsableAt(GRANTED_AT)).isTrue();

		assertThat(grant.isUsableAt(GRANTED_AT.plusYears(1))).isTrue();
	}

	@Test
	@DisplayName("동의를 철회하면 만료 전이라도 사용할 수 없다")
	void rejectsRevokedGrant() {
		AccountAccessGrant grant = grant(GRANTED_AT.plusHours(1));

		LocalDateTime revokedAt = GRANTED_AT.plusMinutes(1);

		grant.revoke(revokedAt);

		assertThat(grant.getRevokedAt()).isEqualTo(revokedAt);

		assertThat(grant.isUsableAt(GRANTED_AT.plusMinutes(2))).isFalse();
	}

	@Test
	@DisplayName("철회를 반복 요청해도 최초 철회 시각을 유지한다")
	void preservesFirstRevocationTime() {
		AccountAccessGrant grant = grant(GRANTED_AT.plusHours(1));

		LocalDateTime firstRevokedAt = GRANTED_AT.plusMinutes(1);

		grant.revoke(firstRevokedAt);
		grant.revoke(GRANTED_AT.plusMinutes(2));

		assertThat(grant.getRevokedAt()).isEqualTo(firstRevokedAt);
	}

	@Test
	@DisplayName("동의 시작 전 시각으로 철회할 수 없다")
	void rejectsRevocationBeforeGrant() {
		AccountAccessGrant grant = grant(GRANTED_AT.plusHours(1));

		assertThatThrownBy(() -> grant.revoke(GRANTED_AT.minusSeconds(1))).isInstanceOf(IllegalArgumentException.class);

		assertThat(grant.getRevokedAt()).isNull();
		assertThat(grant.isUsableAt(GRANTED_AT)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(longs = {-1, 0})
	@DisplayName("만료 시각이 동의 시작 시각보다 늦지 않으면 거부한다")
	void rejectsInvalidExpiry(long secondsAfterGrant) {
		assertThatThrownBy(() -> grant(GRANTED_AT.plusSeconds(secondsAfterGrant))).isInstanceOf(
			IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {"   "})
	@DisplayName("동의 버전이 없거나 공백이면 거부한다")
	void rejectsMissingConsentVersion(String version) {
		assertThatThrownBy(
			() -> new AccountAccessGrant(10L, 1L, ServiceCode.FARM, 100L, Scope.ACCOUNT_VERIFY, version, GRANTED_AT,
				null)).isInstanceOf(IllegalArgumentException.class);
	}

	private AccountAccessGrant grant(LocalDateTime expiresAt) {
		return new AccountAccessGrant(10L, 1L, ServiceCode.FARM, 100L, Scope.ACCOUNT_VERIFY, "v1", GRANTED_AT,
			expiresAt);
	}
}