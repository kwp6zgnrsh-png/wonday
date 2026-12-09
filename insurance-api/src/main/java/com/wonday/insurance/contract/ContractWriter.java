package com.wonday.insurance.contract;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.member.MemberEnrollmentService;
import com.wonday.insurance.platform.FarmPlatformClient.VerifiedWorker;
import com.wonday.insurance.platform.WorkerIdentity;
import com.wonday.insurance.platform.PlatformLinkService;
import com.wonday.insurance.premium.PremiumBillEnrollmentService;
import com.wonday.insurance.product.ProductEnrollmentCatalog;
import com.wonday.insurance.product.ProductEnrollmentCatalog.AvailableProduct;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
class ContractWriter {

	private final MemberEnrollmentService members;
	private final ProductEnrollmentCatalog products;
	private final PlatformLinkService links;
	private final ContractRepository contracts;
	private final Clock clock;
	private final PremiumBillEnrollmentService premiumBills;

	@Transactional
	public long create(long memberId, ContractEnrollmentRequest request, VerifiedWorker worker) {
		return create(memberId, request, request.identity(), worker);
	}

	@Transactional
	public long create(long memberId, ContractEnrollmentRequest request, WorkerIdentity identity, VerifiedWorker worker) {
		// 동일 회원의 동시 가입을 직렬화하고 연락처·동의 연결·계약을 한 번에 저장한다.
		members.lockWorkerAndSaveContact(memberId, identity, worker.phone());
		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
		AvailableProduct product = products.requireAvailable(request.productVersionId(), now);
		if (contracts.hasCurrentContract(memberId, product.productId(), now)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Product is already covered by a current contract");
		}
		links.link(memberId, worker.workerId(), request.consentVersion(), now);
		// 신규 계약의 1년 보장은 GMT+9 달력 기준이다. 기존 계약의 저장된 만기는 변경하지 않는다.
		LocalDateTime end = now.atOffset(ZoneOffset.UTC)
			.atZoneSameInstant(ZoneId.of("GMT+9"))
			.plus(product.coveragePeriod())
			.withZoneSameInstant(ZoneOffset.UTC)
			.toLocalDateTime();
		InsuranceContract contract = contracts.saveAndFlush(
			new InsuranceContract(memberId, product.versionId(), request.termsAccepted(), now, now, end));

		long contractId = contract.getId();

		premiumBills.createForContract(memberId, contractId);

		return contractId;
	}
}
