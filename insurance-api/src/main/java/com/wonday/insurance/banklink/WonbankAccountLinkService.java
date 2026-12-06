package com.wonday.insurance.banklink;

import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankAccountGrantVerificationClient;
import com.wonday.insurance.banking.WonbankAccountGrantVerificationResponse;
import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankAccountLinkService {

	private final WonbankAccountLinkPreparationService preparations;
	private final WonbankAccountGrantVerificationClient client;
	private final WonbankAccountLinkStore store;

	@Transactional(propagation = Propagation.NEVER)
	public WonbankAccountLinkView connect(
		long memberId,
		Purpose purpose,
		WonbankAccountLinkRequest request
	) {
		Objects.requireNonNull(request, "계좌 연결 요청이 필요합니다.");

		// 짧은 읽기 트랜잭션에서 회원 연결과 기존 설정 버전을 확인한다.
		WonbankAccountLinkPreparation preparation =
			preparations.prepare(
				memberId,
				purpose,
				request.accountRef(),
				request.grantRef()
			);

		// 준비 트랜잭션이 종료된 후 원뱅킹을 호출한다.
		WonbankAccountGrantVerificationResponse response =
			client.verify(
				preparation.request(),
				preparation.wonbankLinkId(),
				preparation.customerRef()
			);

		// 별도 트랜잭션에서 현재 권한·설정·만료를 재검사하고 저장한다.
		WonbankAccountLink saved = store.confirm(
			preparation,
			response
		);

		return WonbankAccountLinkView.from(saved);
	}
}