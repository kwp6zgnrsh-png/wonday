package com.wonday.insurance.banklink;

import java.time.OffsetDateTime;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.banklink.WonbankAccountLink.Purpose;

/* kwp6zgnrsh */
public record WonbankAccountLinkView(
	Purpose purpose,
	String accountRef,
	String grantRef,
	String consentVersion,
	@Nullable OffsetDateTime expiresAt,
	OffsetDateTime linkedAt,
	OffsetDateTime verifiedAt
) {

	static WonbankAccountLinkView from(WonbankAccountLink link) {
		Objects.requireNonNull(link, "계좌 연결 정보가 필요합니다.");

		return new WonbankAccountLinkView(
			link.getPurpose(),
			link.getAccountRef(),
			link.getGrantRef(),
			link.getConsentVersion(),
			ApiTime.fromUtc(link.getExpiresAt()),
			Objects.requireNonNull(
				ApiTime.fromUtc(link.getLinkedAt())
			),
			Objects.requireNonNull(
				ApiTime.fromUtc(link.getVerifiedAt())
			)
		);
	}

	@Override
	public String toString() {
		return "WonbankAccountLinkView[REDACTED]";
	}
}