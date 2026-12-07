package com.wonday.farm.salary.dto;

import org.jspecify.annotations.Nullable;

import com.wonday.farm.salary.serialization.SalaryAccountStringDeserializer;
import com.wonday.farm.salary.serialization.SalaryAccountVersionDeserializer;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.annotation.JsonDeserialize;

/* kwp6zgnrsh */
public record SalaryAccountRequest(
	@NotBlank
	@Size(max = 3)
	@JsonDeserialize(using = SalaryAccountStringDeserializer.class)
	String bankCode,

	@NotBlank
	@Size(max = 100)
	@JsonDeserialize(using = SalaryAccountStringDeserializer.class)
	String accountNumber,

	@NotBlank
	@Size(max = 100)
	@JsonDeserialize(using = SalaryAccountStringDeserializer.class)
	String accountHolderName,

	@NotNull
	@PositiveOrZero
	@JsonDeserialize(using = SalaryAccountVersionDeserializer.class)
	Long version,

	@Nullable
	@Pattern(regexp =
		"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-"
			+ "[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
	@JsonDeserialize(using = SalaryAccountStringDeserializer.class)
	String accountRef,

	@Nullable
	@Pattern(regexp =
		"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-"
			+ "[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
	@JsonDeserialize(using = SalaryAccountStringDeserializer.class)
	String grantRef
) {

	// 기존 Java 호출부와 테스트의 생성자는 유지한다.
	public SalaryAccountRequest(
		String bankCode,
		String accountNumber,
		String accountHolderName,
		Long version
	) {
		this(
			bankCode,
			accountNumber,
			accountHolderName,
			version,
			null,
			null
		);
	}

	@Override
	public String toString() {
		return "SalaryAccountRequest[REDACTED]";
	}
}