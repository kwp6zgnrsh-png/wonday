package com.wonday.insurance.claim;

import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.member.MemberAccessService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class AdminDashboardQueryService {
	private final MemberAccessService access;
	private final AdminDashboardRepository dashboard;
	private final AdminClaimQueryService claims;
	private final Clock clock;

	@Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
	public AdminDashboardView.State get(long adminId, String rawDays) {
		access.requireAdmin(adminId);
		if (!"7".equals(rawDays) && !"14".equals(rawDays)) throw new AdminDashboardQueryException();
		int days=Integer.parseInt(rawDays);
		var instant=clock.instant(); var at=instant.atOffset(ZoneOffset.ofHours(9));
		var end=at.toLocalDate(); var start=end.minusDays(days-1);
		var from=start.atStartOfDay().atOffset(ZoneOffset.ofHours(9)).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
		var to=end.plusDays(1).atStartOfDay().atOffset(ZoneOffset.ofHours(9)).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
		var daily=dashboard.days(from,to).stream().collect(Collectors.toMap(AdminDashboardRepository.DayRow::getDate,AdminDashboardRepository.DayRow::getCount));
		// 같은 읽기 스냅샷 안에서 전체 집계와 최신 ID 10건을 조회한다. 없는 날짜는 0건으로 채운다.
		return new AdminDashboardView.State(ApiTime.fromUtc(LocalDateTime.ofInstant(instant,ZoneOffset.UTC)),"GMT+9",days,start,end,
			dashboard.customers(),counts(dashboard.contracts(LocalDateTime.ofInstant(instant,ZoneOffset.UTC))),counts(dashboard.claims()),
			start.datesUntil(end.plusDays(1)).map(date -> new AdminDashboardView.Day(date,daily.getOrDefault(date,0L))).toList(),
			claims.list(adminId,null,null,null,null,10).items());
	}
	private AdminDashboardView.Counts counts(List<AdminDashboardRepository.StatusRow> rows) {
		var items=rows.stream().map(row -> new AdminDashboardView.StatusCount(row.getStatus(),row.getCount())).toList();
		return new AdminDashboardView.Counts(items.stream().mapToLong(AdminDashboardView.StatusCount::count).sum(),items);
	}
}
