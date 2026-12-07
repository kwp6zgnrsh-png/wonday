package com.wonday.farm.banking.accountlink.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.farm.banking.accountlink.client.WonbankAccountGrantVerificationClient;
import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationResponse;
import com.wonday.farm.salary.dto.SalaryAccountRequest;
import com.wonday.farm.salary.dto.SalaryAccountResponse;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class WonbankAccountLinkService {

	private final WonbankAccountLinkPreparationService preparations;
	private final WonbankAccountGrantVerificationClient verificationClient;
	private final WonbankAccountLinkStore store;

	@Transactional(propagation = Propagation.NEVER)
	public SalaryAccountResponse register(long memberId, SalaryAccountRequest request) {
		WonbankAccountLinkPreparation plan = preparations.prepare(memberId, request);

		// 준비 트랜잭션을 커밋하고 잠금을 해제한 뒤 호출한다.
		WonbankAccountGrantVerificationResponse verified = verificationClient.verify(plan.request(),
			plan.wonbankLinkId());

		// 회원·연결·계좌 버전을 다시 확인하고 함께 저장한다.
		return store.save(plan, verified);
	}
}