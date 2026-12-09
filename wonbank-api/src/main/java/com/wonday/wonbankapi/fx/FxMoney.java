package com.wonday.wonbankapi.fx;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class FxMoney {
    public static final long MAX_MINOR = 9_007_199_254_740_991L;
    private FxMoney() { }
    public static long minor(String input, String currency) {
        if (input == null || !("KRW".equals(currency) ? input.matches("[0-9]{1,16}") :
            "USD".equals(currency) && input.matches("[0-9]{1,14}(\\.[0-9]{1,2})?"))) {
            throw new FxException(400, "FX_INVALID_AMOUNT", "금액 형식을 확인해 주세요. USD는 소수점 두 자리까지 입력할 수 있습니다.");
        }
        try {
            long value = new BigDecimal(input).movePointRight("USD".equals(currency) ? 2 : 0).longValueExact();
            requireRange(value);
            return value;
        } catch (ArithmeticException failure) { throw invalidAmount(); }
    }
    public static String display(long minor, String currency) {
        return BigDecimal.valueOf(minor, "USD".equals(currency) ? 2 : 0).toPlainString();
    }
    public static long convert(long debitMinor, String sourceCurrency, BigDecimal krwPerUsd) {
        requireRange(debitMinor);
        if (krwPerUsd == null || krwPerUsd.signum() <= 0) throw invalidAmount();
        try {
            BigDecimal source = BigDecimal.valueOf(debitMinor);
            BigDecimal credit = "KRW".equals(sourceCurrency) ? source.multiply(BigDecimal.valueOf(100)).divide(krwPerUsd, 0, RoundingMode.DOWN) :
                "USD".equals(sourceCurrency) ? source.multiply(krwPerUsd).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN) : null;
            if (credit == null) throw invalidAmount();
            long value = credit.longValueExact(); requireRange(value); return value;
        } catch (ArithmeticException failure) { throw invalidAmount(); }
    }
    private static void requireRange(long value) { if (value <= 0 || value > MAX_MINOR) throw invalidAmount(); }
    private static FxException invalidAmount() { return new FxException(400, "FX_INVALID_AMOUNT", "환전 후 최소 단위 이상인 금액과 입력 가능한 한도를 확인해 주세요."); }
}
