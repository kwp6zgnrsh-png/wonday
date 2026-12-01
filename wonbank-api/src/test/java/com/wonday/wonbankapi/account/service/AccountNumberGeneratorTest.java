package com.wonday.wonbankapi.account.service;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.wonday.wonbankapi.account.service.AccountNumberGenerator.DepositType;

@DisplayName("계좌번호 생성기 단위 테스트")
class AccountNumberGeneratorTest {

	@ParameterizedTest
	@CsvSource({"SAVINGS_DEPOSIT,1002", "CORPORATE_FREE_DEPOSIT,1005"})
	@DisplayName("예금 종류별 접두부와 숫자 9자리로 계좌번호를 생성한다")
	void generatesNumberForDepositType(DepositType type, String prefix) {
		AccountNumberGenerator generator = new AccountNumberGenerator();
		for (int index = 0; index < 100; index++) {
			assertThat(generator.generate(type)).matches(prefix + "[0-9]{9}");
		}
	}

	@Test
	@DisplayName("예금 종류가 없으면 계좌번호를 생성하지 않는다")
	void rejectsMissingDepositType() {
		assertThatThrownBy(() -> new AccountNumberGenerator().generate(null)).isInstanceOf(NullPointerException.class);
	}
}
