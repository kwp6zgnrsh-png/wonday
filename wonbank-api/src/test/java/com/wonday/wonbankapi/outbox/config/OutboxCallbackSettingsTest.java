package com.wonday.wonbankapi.outbox.config;

import static org.assertj.core.api.Assertions.*;

import java.net.URI;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.outbox.config.OutboxCallbackSettings.CallbackTarget;
import com.wonday.wonbankapi.outbox.exception.OutboxDeliveryException;

@DisplayName("outbox 외부 통지 설정 단위 테스트")
class OutboxCallbackSettingsTest {

	private static final String FARM_URL = "http://127.0.0.1:8080/api/internal/bank-events";

	private static final String INSURANCE_URL = "https://insurance.example.com/api/internal/bank-events";

	private static final String FARM_TOKEN = "farm-callback-test-token";
	private static final String INSURANCE_TOKEN = "insurance-callback-test-token";

	@Test
	@DisplayName("농업·보험 서비스별 URL과 토큰을 구분해서 반환한다")
	void selectsTargetByService() {
		OutboxCallbackSettings settings = configured();

		CallbackTarget farm = settings.requireTarget(ClientService.FARM);
		CallbackTarget insurance = settings.requireTarget(ClientService.INSURANCE);

		assertThat(farm.uri()).isEqualTo(URI.create(FARM_URL));
		assertThat(farm.token()).isEqualTo(FARM_TOKEN);

		assertThat(insurance.uri()).isEqualTo(URI.create(INSURANCE_URL));
		assertThat(insurance.token()).isEqualTo(INSURANCE_TOKEN);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", " ", "\t"})
	@DisplayName("빈 설정으로도 객체는 생성되지만 외부 전송 대상 조회는 거절한다")
	void allowsUnconfiguredStartupButRejectsDelivery(String empty) {
		OutboxCallbackSettings settings = new OutboxCallbackSettings(empty, empty, empty, empty);

		assertNotConfigured(() -> settings.requireTarget(ClientService.FARM));
		assertNotConfigured(() -> settings.requireTarget(ClientService.INSURANCE));
	}

	@ParameterizedTest
	@ValueSource(strings = {"farm-url", "farm-token", "insurance-url", "insurance-token"})
	@DisplayName("URL 또는 토큰이 누락된 서비스만 전송을 거절한다")
	void rejectsIncompleteTargetWithoutBlockingOtherService(String missing) {
		OutboxCallbackSettings settings = new OutboxCallbackSettings(missing.equals("farm-url") ? "" : FARM_URL,
			missing.equals("farm-token") ? "" : FARM_TOKEN, missing.equals("insurance-url") ? "" : INSURANCE_URL,
			missing.equals("insurance-token") ? "" : INSURANCE_TOKEN);

		if (missing.startsWith("farm")) {
			assertNotConfigured(() -> settings.requireTarget(ClientService.FARM));

			assertThat(settings.requireTarget(ClientService.INSURANCE).uri()).isEqualTo(URI.create(INSURANCE_URL));
		} else {
			assertNotConfigured(() -> settings.requireTarget(ClientService.INSURANCE));

			assertThat(settings.requireTarget(ClientService.FARM).uri()).isEqualTo(URI.create(FARM_URL));
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"/api/internal/bank-events", "ftp://example.com/bank-events", "file:///tmp/bank-events",
		"http:///bank-events", "http://user:password@example.com/bank-events",
		"http://example.com/bank-events?token=value", "http://example.com/bank-events#fragment",
		" http://example.com/bank-events", "http://example.com/bank events"})
	@DisplayName("허용하지 않는 URL 형식은 설정 단계에서 거절한다")
	void rejectsMalformedCallbackUrl(String invalidUrl) {
		assertThatThrownBy(
			() -> new OutboxCallbackSettings(invalidUrl, FARM_TOKEN, INSURANCE_URL, INSURANCE_TOKEN)).isInstanceOf(
			IllegalStateException.class);

		assertThatThrownBy(
			() -> new OutboxCallbackSettings(FARM_URL, FARM_TOKEN, invalidUrl, INSURANCE_TOKEN)).isInstanceOf(
			IllegalStateException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"token value", " token", "token ", "token\nvalue", "token\r\nvalue", "token\tvalue", "토큰"})
	@DisplayName("공백·개행·비ASCII 문자가 포함된 토큰은 설정 단계에서 거절한다")
	void rejectsUnsafeToken(String invalidToken) {
		assertThatThrownBy(
			() -> new OutboxCallbackSettings(FARM_URL, invalidToken, INSURANCE_URL, INSURANCE_TOKEN)).isInstanceOf(
			IllegalStateException.class);

		assertThatThrownBy(
			() -> new OutboxCallbackSettings(FARM_URL, FARM_TOKEN, INSURANCE_URL, invalidToken)).isInstanceOf(
			IllegalStateException.class);
	}

	@Test
	@DisplayName("원뱅킹은 외부 전송 대상으로 조회할 수 없다")
	void rejectsWonbankAsExternalTarget() {
		OutboxCallbackSettings settings = configured();

		assertThatThrownBy(() -> settings.requireTarget(ClientService.WONBANK)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("전송 대상의 문자열 표현에 URL과 토큰을 노출하지 않는다")
	void hidesTargetDetailsFromToString() {
		CallbackTarget target = configured().requireTarget(ClientService.FARM);

		assertThat(target.toString()).isEqualTo("CallbackTarget[REDACTED]").doesNotContain(FARM_URL, FARM_TOKEN);
	}

	private OutboxCallbackSettings configured() {
		return new OutboxCallbackSettings(FARM_URL, FARM_TOKEN, INSURANCE_URL, INSURANCE_TOKEN);
	}

	private void assertNotConfigured(Runnable action) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(OutboxDeliveryException.class,
			exception -> assertThat(exception.getErrorCode()).isEqualTo("CALLBACK_NOT_CONFIGURED"));
	}
}