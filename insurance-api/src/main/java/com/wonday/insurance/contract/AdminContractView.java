package com.wonday.insurance.contract;

import java.time.OffsetDateTime;
import java.util.List;

final class AdminContractView {
	private AdminContractView() {}
	record Page<T>(List<T> items, boolean hasMore, Long nextBeforeId) {}
	record Summary(long id, long memberId, String memberName, long productVersionId, String productCode,
		String productName, int productVersionNo, String status, OffsetDateTime acceptedAt, OffsetDateTime coverageFrom, OffsetDateTime coverageTo) {}
	record Detail(Summary contract, String termsText) {}
}
