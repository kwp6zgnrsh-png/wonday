package com.wonday.wonbankapi.fx;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
class FxMoneyTest {
    @Test void amountsAreExactAndInvalidPrecisionIsRejected() {
        assertThat(FxMoney.minor("12.34", "USD")).isEqualTo(1234);
        assertThat(FxMoney.display(1234, "USD")).isEqualTo("12.34");
        for (String bad : new String[]{"0", "-1", "1e3", "1.001", "NaN", "90071992547409.92"}) assertThatThrownBy(() -> FxMoney.minor(bad,"USD")).isInstanceOf(FxException.class);
        assertThatThrownBy(() -> FxMoney.minor("1.1","KRW")).isInstanceOf(FxException.class);
    }
    @Test void flooringNeverCreatesMoneyOnARoundTrip() {
        var rate = new BigDecimal("1320.54321987");
        for (long won : new long[]{100, 1321, 10000, 1000000}) {
            long cents = FxMoney.convert(won,"KRW",rate);
            assertThat(FxMoney.convert(cents,"USD",rate)).isLessThanOrEqualTo(won);
        }
        assertThatThrownBy(() -> FxMoney.convert(1,"KRW",rate)).isInstanceOf(FxException.class);
    }
}
