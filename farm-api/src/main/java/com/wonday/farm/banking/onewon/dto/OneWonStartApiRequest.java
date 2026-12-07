package com.wonday.farm.banking.onewon.dto;

import com.wonday.farm.banking.serialization.BankingStringDeserializer;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import tools.jackson.databind.annotation.JsonDeserialize;

/* kwp6zgnrsh */
public record OneWonStartApiRequest(@NotBlank @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-"
	+ "[0-9a-fA-F]{4}-[0-9a-fA-F]{12}") @JsonDeserialize(using = BankingStringDeserializer.class) String requestRef,

									@NotBlank @Pattern(regexp = "[0-9]{3}") @JsonDeserialize(using = BankingStringDeserializer.class) String bankCode,

									@NotBlank @Pattern(regexp = "(?:[0-9]{13}|[0-9]{4}-[0-9]{3}-[0-9]{6})") @JsonDeserialize(using = BankingStringDeserializer.class) String accountNumber) {

	@Override
	public String toString() {
		return "OneWonStartApiRequest[REDACTED]";
	}
}