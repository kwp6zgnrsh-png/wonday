package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/* kwp6zgnrsh */
@DisplayName("보험료 자동 납부 설정 Entity 단위 테스트")
class PremiumAutoPaymentTest {

	private static final long CONTRACT_ID = 42L;

	private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 6, 1, 0, 0, 123_456_000);

	@Test
	@DisplayName("새 설정은 자동 납부 미신청 상태다")
	void createsDisabledSetting() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		assertThat(setting.getId()).isNull();
		assertThat(setting.getContractId()).isEqualTo(CONTRACT_ID);
		assertThat(setting.isEnabled()).isFalse();
		assertThat(setting.getEnabledAt()).isNull();
		assertThat(setting.getDisabledAt()).isNull();
		assertThat(setting.getCreatedAt()).isEqualTo(NOW);
		assertThat(setting.getUpdatedAt()).isEqualTo(NOW);
		assertThat(setting.getVersion()).isZero();
	}

	@Test
	@DisplayName("신청하면 활성화하고 신청 시각을 저장한다")
	void enablesAutoPayment() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		LocalDateTime enabledAt = NOW.plusMinutes(1);

		setting.enable(enabledAt);

		assertThat(setting.isEnabled()).isTrue();
		assertThat(setting.getEnabledAt()).isEqualTo(enabledAt);
		assertThat(setting.getDisabledAt()).isNull();
		assertThat(setting.getUpdatedAt()).isEqualTo(enabledAt);
		assertThat(setting.getCreatedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("이미 신청된 상태의 재요청은 시각을 변경하지 않는다")
	void repeatedEnablePreservesTime() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		LocalDateTime firstEnabledAt = NOW.plusMinutes(1);

		setting.enable(firstEnabledAt);
		setting.enable(NOW.plusMinutes(2));

		assertThat(setting.isEnabled()).isTrue();
		assertThat(setting.getEnabledAt()).isEqualTo(firstEnabledAt);
		assertThat(setting.getUpdatedAt()).isEqualTo(firstEnabledAt);
	}

	@Test
	@DisplayName("해제하면 비활성화하고 마지막 신청 시각을 유지한다")
	void disablesAutoPayment() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		LocalDateTime enabledAt = NOW.plusMinutes(1);
		LocalDateTime disabledAt = NOW.plusMinutes(2);

		setting.enable(enabledAt);
		setting.disable(disabledAt);

		assertThat(setting.isEnabled()).isFalse();
		assertThat(setting.getEnabledAt()).isEqualTo(enabledAt);
		assertThat(setting.getDisabledAt()).isEqualTo(disabledAt);
		assertThat(setting.getUpdatedAt()).isEqualTo(disabledAt);
	}

	@Test
	@DisplayName("이미 해제된 상태의 재요청은 해제 시각을 변경하지 않는다")
	void repeatedDisablePreservesTime() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		LocalDateTime disabledAt = NOW.plusMinutes(2);

		setting.enable(NOW.plusMinutes(1));
		setting.disable(disabledAt);
		setting.disable(NOW.plusMinutes(3));

		assertThat(setting.getDisabledAt()).isEqualTo(disabledAt);
		assertThat(setting.getUpdatedAt()).isEqualTo(disabledAt);
	}

	@Test
	@DisplayName("신청한 적 없는 설정의 해제 요청은 상태를 변경하지 않는다")
	void disablingInitialSettingDoesNothing() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		setting.disable(NOW.plusMinutes(1));

		assertThat(setting.isEnabled()).isFalse();
		assertThat(setting.getEnabledAt()).isNull();
		assertThat(setting.getDisabledAt()).isNull();
		assertThat(setting.getUpdatedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("해제 후 재신청하면 새 신청 시각과 마지막 해제 시각을 보관한다")
	void enablesAgainAfterDisable() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		LocalDateTime disabledAt = NOW.plusMinutes(2);
		LocalDateTime reenabledAt = NOW.plusMinutes(3);

		setting.enable(NOW.plusMinutes(1));
		setting.disable(disabledAt);
		setting.enable(reenabledAt);

		assertThat(setting.isEnabled()).isTrue();
		assertThat(setting.getEnabledAt()).isEqualTo(reenabledAt);
		assertThat(setting.getDisabledAt()).isEqualTo(disabledAt);
		assertThat(setting.getUpdatedAt()).isEqualTo(reenabledAt);
		assertThat(setting.getCreatedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("시계가 생성 시각 이전으로 조정돼도 신청 시각을 되돌리지 않는다")
	void boundsEnableTimeByCreation() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		setting.enable(NOW.minusMinutes(1));

		assertThat(setting.getEnabledAt()).isEqualTo(NOW);
		assertThat(setting.getUpdatedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("시계가 신청 시각 이전으로 조정돼도 해제 시각을 되돌리지 않는다")
	void boundsDisableTimeByPreviousChange() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		LocalDateTime enabledAt = NOW.plusMinutes(2);

		setting.enable(enabledAt);
		setting.disable(NOW.plusMinutes(1));

		assertThat(setting.isEnabled()).isFalse();
		assertThat(setting.getDisabledAt()).isEqualTo(enabledAt);
		assertThat(setting.getUpdatedAt()).isEqualTo(enabledAt);
	}

	@Test
	@DisplayName("시계가 해제 시각 이전으로 조정돼도 재신청 시각을 되돌리지 않는다")
	void boundsReenableTimeByPreviousChange() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		LocalDateTime disabledAt = NOW.plusMinutes(2);

		setting.enable(NOW.plusMinutes(1));
		setting.disable(disabledAt);
		setting.enable(NOW.plusMinutes(1));

		assertThat(setting.isEnabled()).isTrue();
		assertThat(setting.getEnabledAt()).isEqualTo(disabledAt);
		assertThat(setting.getUpdatedAt()).isEqualTo(disabledAt);
	}

	@Test
	@DisplayName("생성·신청·해제 시각은 마이크로초 단위로 절삭한다")
	void truncatesTimePrecision() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW.plusNanos(789));

		setting.enable(NOW.plusMinutes(1).plusNanos(789));
		setting.disable(NOW.plusMinutes(2).plusNanos(789));

		assertThat(setting.getCreatedAt()).isEqualTo(NOW);
		assertThat(setting.getEnabledAt()).isEqualTo(NOW.plusMinutes(1));
		assertThat(setting.getDisabledAt()).isEqualTo(NOW.plusMinutes(2));
		assertThat(setting.getUpdatedAt()).isEqualTo(NOW.plusMinutes(2));
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L})
	@DisplayName("계약 ID는 양수여야 한다")
	void rejectsInvalidContractId(long contractId) {
		assertThatThrownBy(() -> PremiumAutoPayment.create(contractId, NOW)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("생성 시각이 없으면 거절한다")
	void rejectsMissingCreationTime() {
		assertThatThrownBy(() -> PremiumAutoPayment.create(CONTRACT_ID, null)).isInstanceOf(NullPointerException.class);
	}

	@Test
	@DisplayName("저장 범위를 벗어난 신청은 기존 상태를 변경하지 않는다")
	void rejectsEnableOutsideDatabaseRange() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		assertThatThrownBy(() -> setting.enable(LocalDateTime.of(10000, 1, 1, 0, 0))).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(setting.isEnabled()).isFalse();
		assertThat(setting.getEnabledAt()).isNull();
		assertThat(setting.getUpdatedAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("저장 범위를 벗어난 해제는 기존 신청을 유지한다")
	void rejectsDisableOutsideDatabaseRange() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		setting.enable(NOW.plusMinutes(1));

		assertThatThrownBy(() -> setting.disable(LocalDateTime.of(999, 12, 31, 0, 0))).isInstanceOf(
			IllegalArgumentException.class);

		assertThat(setting.isEnabled()).isTrue();
		assertThat(setting.getDisabledAt()).isNull();
		assertThat(setting.getUpdatedAt()).isEqualTo(NOW.plusMinutes(1));
	}

	@Test
	@DisplayName("문자열 표현에 계약 정보를 노출하지 않는다")
	void redactsDetails() {
		PremiumAutoPayment setting = PremiumAutoPayment.create(CONTRACT_ID, NOW);

		assertThat(setting.toString()).isEqualTo("PremiumAutoPayment[REDACTED]");
	}
}