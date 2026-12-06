package com.wonday.insurance.banklink;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.member.MemberAccessService;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankMemberLinkQueryService {

	private final MemberAccessService members;
	private final WonbankMemberLinkRepository links;

	@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
	public WonbankMemberLinkView find(long memberId) {
		members.requireWorker(memberId);

		return links.findByMemberId(memberId)
			.map(WonbankMemberLinkView::from)
			.orElseGet(() -> WonbankMemberLinkView.unlinked(memberId));
	}
}