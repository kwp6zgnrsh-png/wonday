package com.wonday.insurance.contract;

import com.wonday.insurance.platform.WorkerIdentity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Positive;

public record ContractEnrollmentRequest(
	@Positive long productVersionId,
	@AssertTrue boolean termsAccepted,
	@AssertTrue boolean platformConsentAccepted,
	@NotBlank @Size(max = 64) String consentVersion,
	// 비우면 회원가입 때 저장한 본인정보(암호화된 식별번호)로 농업 플랫폼 근로자를 다시 확인한다.
	@Valid WorkerIdentity identity
) {}
