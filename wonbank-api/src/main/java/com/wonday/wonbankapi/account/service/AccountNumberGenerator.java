package com.wonday.wonbankapi.account.service;

import java.security.SecureRandom;
import java.util.Objects;

import org.springframework.stereotype.Component;

import lombok.Getter;

@Component
public class AccountNumberGenerator {

	@Getter
	public enum DepositType {
		SAVINGS_DEPOSIT("1002"), CORPORATE_FREE_DEPOSIT("1005");

		private final String prefix;

		DepositType(String prefix) {
			this.prefix = prefix;
		}

	}

	private final SecureRandom random = new SecureRandom();

	public String generate(DepositType depositType) {
		Objects.requireNonNull(depositType, "예금 종류가 필요합니다.");

		StringBuilder number = new StringBuilder(13);
		number.append(depositType.getPrefix());

		for (int index = 0; index < 9; index++) {
			number.append(random.nextInt(10));
		}

		return number.toString();
	}
}