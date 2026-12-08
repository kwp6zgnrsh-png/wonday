package com.wonday.insurance.premium;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.insurance.member.MemberPrincipal;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequestMapping(value = "/api/contracts/{contractId}/premium-payments", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
class PremiumPaymentApi {

	private final PremiumPaymentService service;

	@PostMapping("/{installmentNumber}")
	ResponseEntity<PremiumBillView> pay(@AuthenticationPrincipal MemberPrincipal member,
		@PathVariable("contractId") String contractId, @PathVariable("installmentNumber") String installmentNumber,
		@RequestBody(required = false) @Nullable JsonNode selection) {
		long id = parseContractId(contractId);
		int installment = parseInstallmentNumber(installmentNumber);
		PremiumBillView result;
		if (selection == null) {
			result = service.pay(member.memberId(), id, installment);
		} else {
			JsonNode honey = selection.get("honeyAmount");
			if (!selection.isObject() || selection.size() != 1 || honey == null || !honey.isIntegralNumber()
				|| !honey.canConvertToLong() || honey.longValue() < 0) throw invalidRequest();
			result = service.pay(member.memberId(), id, installment, honey.longValue());
		}

		HttpStatus status = switch (result.status()) {
			case "PAID" -> HttpStatus.OK;
			case "CONFIRMING" -> HttpStatus.ACCEPTED;
			default -> throw new PremiumBillingException(HttpStatus.CONFLICT, "PREMIUM_PAYMENT_NOT_ALLOWED",
				"현재 청구 상태에서는 납부를 진행할 수 없습니다.");
		};

		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(result);
	}

	private long parseContractId(String value) {
		if (!value.matches("[1-9][0-9]{0,18}")) {
			throw invalidRequest();
		}

		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw invalidRequest();
		}
	}

	private int parseInstallmentNumber(String value) {
		if (!value.matches("[1-9][0-9]?")) {
			throw invalidRequest();
		}

		int installmentNumber = Integer.parseInt(value);

		if (installmentNumber > 12) {
			throw invalidRequest();
		}

		return installmentNumber;
	}

	private PremiumBillingException invalidRequest() {
		return new PremiumBillingException(HttpStatus.BAD_REQUEST, "INVALID_PREMIUM_PAYMENT_REQUEST",
			"보험 계약과 납부 회차를 확인해 주세요.");
	}
}