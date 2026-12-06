package com.wonday.insurance.banklink;

import org.jspecify.annotations.Nullable;

import com.wonday.insurance.member.IdentityType;
import com.wonday.insurance.member.MemberRole;
import com.wonday.insurance.member.NationalityType;

/* kwp6zgnrsh */
record WonbankMemberSource(
	long memberId,
	String name,
	MemberRole role,
	@Nullable String phone,
	@Nullable NationalityType nationalityType,
	@Nullable IdentityType identityType,
	@Nullable String identityNumberCiphertext
) {

	@Override
	public String toString() {
		return "WonbankMemberSource[REDACTED]";
	}
}