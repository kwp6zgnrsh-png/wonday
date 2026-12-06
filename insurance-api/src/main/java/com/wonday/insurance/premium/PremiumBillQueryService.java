package com.wonday.insurance.premium;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class PremiumBillQueryService {

	private final PremiumBillingSourceReader sources;
	private final PremiumBillRepository bills;

	@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
	public List<PremiumBillView> find(long memberId, long contractId) {
		// 현재 근로자 권한과 계약 소유자를 확인한다.
		// 보험료 조건을 다시 파싱하거나 기존 금액을 재계산하지 않는다.
		sources.read(memberId, contractId);

		return bills.findByContractIdOrderByInstallmentNumberAsc(contractId)
			.stream()
			.map(PremiumBillView::from)
			.toList();
	}
}