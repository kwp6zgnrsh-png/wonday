package com.wonday.insurance.banklink;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.member.MemberAccessService;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankAccountLinkQueryService {

	private final MemberAccessService members;
	private final WonbankAccountLinkRepository accountLinks;

	@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
	public List<WonbankAccountLinkView> findMyAccounts(long memberId) {
		members.requireWorker(memberId);

		return accountLinks.findByMemberIdAndUnlinkedAtIsNullOrderByPurposeAsc(memberId)
			.stream()
			.map(WonbankAccountLinkView::from)
			.toList();
	}
}