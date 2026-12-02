package com.wonday.wonbankapi.memberlink.dto;

import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;

public record MemberLinkResponse(
	Long linkId,
	String customerRef,
	ServiceCode serviceCode,
	String externalMemberId
) {

	public static MemberLinkResponse from(
		ExternalMemberLink link,
		String customerRef
	) {
		return new MemberLinkResponse(
			link.getId(),
			customerRef,
			link.getServiceCode(),
			link.getExternalMemberId()
		);
	}
}