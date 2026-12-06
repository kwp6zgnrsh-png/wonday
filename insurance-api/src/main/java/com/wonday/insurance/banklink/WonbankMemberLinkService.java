package com.wonday.insurance.banklink;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.banking.WonbankMemberLinkClient;
import com.wonday.insurance.banking.WonbankMemberLinkRequest;
import com.wonday.insurance.banking.WonbankMemberLinkResponse;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankMemberLinkService {

	private final WonbankMemberIdentityReader identityReader;
	private final WonbankMemberLinkClient client;
	private final WonbankMemberLinkStore store;

	@Transactional(propagation = Propagation.NEVER)
	public WonbankMemberLinkView link(long memberId) {
		// 읽기 트랜잭션이 끝난 뒤 요청 DTO만 반환된다.
		WonbankMemberLinkRequest request = identityReader.read(memberId);

		// DB 트랜잭션과 잠금을 유지하지 않고 외부 호출한다.
		WonbankMemberLinkResponse response = client.link(request);

		// 별도 트랜잭션에서 현재 정보와 권한을 다시 검증한다.
		WonbankMemberLink saved = store.confirm(memberId, request, response);

		return WonbankMemberLinkView.from(saved);
	}
}