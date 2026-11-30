package com.wonday.insurance.internalfarm;

import com.wonday.insurance.contract.ContractStatusCatalog;
import com.wonday.insurance.platform.PlatformWorkerCatalog;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class FarmInsuranceStatusService {

	private final PlatformWorkerCatalog workers;
	private final ContractStatusCatalog contracts;
	private final Clock clock;

	// 연결·계약을 같은 읽기 트랜잭션에서 확인한다. 원격 호출·갱신·연동 생성은 하지 않는다.
	@Transactional(readOnly = true)
	public Status find(long workerId) {
		Long memberId = workers.findVerifiedMemberId(workerId).orElse(null);
		if (memberId == null) return Status.LINK_REQUIRED;
		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
		return contracts.hasValidContract(memberId, now) ? Status.INSURED : Status.NOT_INSURED;
	}

	enum Status { INSURED, NOT_INSURED, LINK_REQUIRED }
}
