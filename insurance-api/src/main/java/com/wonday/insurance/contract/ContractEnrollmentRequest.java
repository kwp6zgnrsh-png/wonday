package com.wonday.insurance.contract;

import com.wonday.insurance.platform.WorkerIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record ContractEnrollmentRequest(
	@Positive long productVersionId,
	@AssertTrue boolean termsAccepted,
	@AssertTrue boolean platformConsentAccepted,
	@NotBlank @Size(max = 64) String consentVersion,
	@NotNull @Valid WorkerIdentity identity
) {}
