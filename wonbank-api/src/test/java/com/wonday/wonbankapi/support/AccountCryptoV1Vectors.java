package com.wonday.wonbankapi.support;

/**
 * 기존 v1 저장 형식의 고정 호환성 벡터. 실제 환경에서 사용하지 않는 합성 키다.
 * Python 표준 라이브러리로 독립 계산한 값을 보관하며 테스트 실행 중 재계산하지 않는다.
 * 계산식: hmac.new(bytes([2]) * 32, message.encode("utf-8"), hashlib.sha256).hexdigest()
 * 계좌 message: "wonbank-account:v1:020:1002123456789"
 * 키 검증 message: "wonbank:key-check:account-number-hmac:v1"
 */
public final class AccountCryptoV1Vectors {

	public static final String ENCRYPTION_KEY = "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=";
	public static final String HMAC_KEY = "AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=";
	public static final String BANK_CODE = "020";
	public static final String ACCOUNT_NUMBER = "1002123456789";
	public static final String ACCOUNT_HMAC = "21b7ad21633cd587b2432de2b19724cb5aee2e606808273dee6b26f6c80d522a";
	public static final String KEY_VERIFICATION = "0631b251a929766503f26be3ba18b4e9893b2c49e08c1cd1f50ee2428b084c33";

	private AccountCryptoV1Vectors() {
	}
}
