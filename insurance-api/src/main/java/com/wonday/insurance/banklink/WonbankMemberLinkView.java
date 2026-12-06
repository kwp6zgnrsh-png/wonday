package com.wonday.insurance.banklink;

import java.time.OffsetDateTime;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.wonday.insurance.api.ApiTime;

/* kwp6zgnrsh */
public record WonbankMemberLinkView(long memberId, boolean linked, @Nullable Long linkId, @Nullable String customerRef,
									@Nullable OffsetDateTime linkedAt, @Nullable OffsetDateTime lastVerifiedAt) {

	static WonbankMemberLinkView from(WonbankMemberLink link) {
		Objects.requireNonNull(link, "저장된 원뱅킹 연결 정보가 필요합니다.");

		return new WonbankMemberLinkView(link.getMemberId(), true, link.getWonbankLinkId(),
			link.getWonbankCustomerRef(), Objects.requireNonNull(ApiTime.fromUtc(link.getLinkedAt())),
			Objects.requireNonNull(ApiTime.fromUtc(link.getLastVerifiedAt())));
	}

	static WonbankMemberLinkView unlinked(long memberId) {
		if (memberId <= 0) {
			throw new IllegalArgumentException("유효한 보험 회원 ID가 필요합니다.");
		}

		return new WonbankMemberLinkView(memberId, false, null, null, null, null);
	}

	@Override
	public String toString() {
		return "WonbankMemberLinkView[REDACTED]";
	}
}