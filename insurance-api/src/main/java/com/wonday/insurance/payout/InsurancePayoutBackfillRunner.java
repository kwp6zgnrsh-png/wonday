package com.wonday.insurance.payout;

import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import lombok.extern.slf4j.Slf4j;

/* kwp6zgnrsh */
@Slf4j
@Component
@ConditionalOnProperty(name = "insurance.payout.backfill.enabled", havingValue = "true")
class InsurancePayoutBackfillRunner implements ApplicationRunner {

	private final InsurancePayoutBackfillService backfill;
	private final List<Long> claimIds;

	InsurancePayoutBackfillRunner(InsurancePayoutBackfillService backfill,
		@Value("${insurance.payout.backfill.confirmed-unpaid-claim-ids:}") String confirmedUnpaidClaimIds) {
		this.backfill = backfill;
		this.claimIds = parseClaimIds(confirmedUnpaidClaimIds);
	}

	@Override
	public void run(ApplicationArguments arguments) {
		for (Long claimId : claimIds) {
			long payoutId = backfill.backfillConfirmedUnpaidClaim(claimId.longValue());

			log.info("기존 승인 청구 지급 행 이관 확인: claimCaseId={}, payoutId={}", claimId, payoutId);
		}
	}

	private static List<Long> parseClaimIds(String value) {
		if (value == null || value.isBlank()) {
			throw new IllegalArgumentException("미지급을 확인한 이관 대상 청구 ID를 지정해야 합니다.");
		}

		List<Long> ids = Arrays.stream(value.split(",", -1))
			.map(String::strip)
			.map(InsurancePayoutBackfillRunner::parsePositiveId)
			.distinct()
			.sorted()
			.toList();

		if (ids.size() > 1000) {
			throw new IllegalArgumentException("한 번에 이관할 청구는 1000건 이하여야 합니다.");
		}

		return ids;
	}

	private static Long parsePositiveId(String value) {
		if (!value.matches("[1-9][0-9]*")) {
			throw new IllegalArgumentException("이관 대상 청구 ID는 양의 10진수여야 합니다.");
		}

		try {
			return Long.valueOf(value);
		} catch (NumberFormatException exception) {
			throw new IllegalArgumentException("이관 대상 청구 ID가 저장 범위를 벗어났습니다.", exception);
		}
	}
}