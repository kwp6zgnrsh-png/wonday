package com.wonday.insurance.member;

import java.time.OffsetDateTime;
import java.util.List;

/** 관리자 업무에 필요한 항목만 내보낸다. 로그인·식별번호·계좌 원문은 포함하지 않는다. */
final class AdminCustomerView {
	private AdminCustomerView() {}
	record Page<T>(List<T> items, boolean hasMore, Long nextBeforeId) {}
	record Customer(long id, String name, NationalityType nationalityType, String phoneMasked) {}
	record Link(boolean linked, boolean consentRequired, String consentVersion, OffsetDateTime consentedAt) {}
	record Detail(Customer customer, Link platformLink) {}
	record Contract(long id, long memberId, long productVersionId, String productName, int productVersionNo,
		String status, OffsetDateTime acceptedAt, OffsetDateTime coverageFrom, OffsetDateTime coverageTo) {}
}
