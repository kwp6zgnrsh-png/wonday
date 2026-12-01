package com.wonday.insurance.claim;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

final class AdminDashboardView {
	private AdminDashboardView() {}
	record StatusCount(String status, long count) {}
	record Counts(long total, List<StatusCount> byStatus) {}
	record Day(LocalDate date, long count) {}
	record State(OffsetDateTime generatedAt, String timezone, int days, LocalDate fromDate, LocalDate toDate,
		long customerCount, Counts contracts, Counts claims, List<Day> dailyClaims, List<AdminClaimView.Summary> recentClaims) {}
}
