package com.wonday.wonbankapi.memberlink.security;

import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;

public record MemberLinkServicePrincipal(ServiceCode serviceCode) {
}