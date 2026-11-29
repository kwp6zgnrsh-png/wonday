package com.wonday.farm.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Optional;

import com.wonday.farm.application.testsupport.MyApplicationRows;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import com.wonday.farm.work.repository.WorkApplicantRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.work.service.WorkApplicantQueryService;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import com.wonday.farm.work.testsupport.WorkApplicantRows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

// APP-04(내 지원)·WORK-01(지원자) 응답의 notSelectedReasonCode 전달. 실제 매퍼·코드 목록, 조회 행은 가상(SQL 결과 아님).
@DisplayName("CHANGE-05 미선정 사유(notSelectedReasonCode) 응답 매핑")
class NotSelectedReasonMappingTest {
	private final ApplicationConditionMapper mapper = new ApplicationConditionMapper(new AgriculturalCodeCatalog());

	@Test
	@DisplayName("APP-04 목록·상세: WORK_CANCELLED 전달, 과거 사유 미상은 null 유지")
	void myApplications() {
		var cancelled = MyApplicationRows.row(v -> { v.put("applicationStatus", "NOT_SELECTED"); v.put("displayStatus", "NOT_SELECTED");
			v.put("notSelectedReasonCode", "WORK_CANCELLED"); });
		assertThat(mapper.item(cancelled).notSelectedReasonCode()).isEqualTo("WORK_CANCELLED");
		assertThat(mapper.detail(cancelled).notSelectedReasonCode()).isEqualTo("WORK_CANCELLED");
		var unknown = MyApplicationRows.row(v -> { v.put("applicationStatus", "NOT_SELECTED"); v.put("displayStatus", "NOT_SELECTED"); });
		assertThat(mapper.item(unknown).notSelectedReasonCode()).isNull();
		assertThat(mapper.detail(unknown).notSelectedReasonCode()).isNull();
		var json = JsonMapper.builder().build().readTree(JsonMapper.builder().build().writeValueAsString(mapper.item(unknown)));
		assertThat(json.has("notSelectedReasonCode")).isTrue();
		assertThat(json.get("notSelectedReasonCode").isNull()).isTrue();
	}

	@Test
	@DisplayName("WORK-01 지원자 목록·상세: 같은 값 전달")
	void applicants() {
		var members = mock(MemberRepository.class);
		var repository = mock(WorkApplicantRepository.class);
		var schedules = mock(WorkScheduleRepository.class);
		var service = new WorkApplicantQueryService(members, repository, schedules, mapper);
		given(members.findById(WorkApplicantRows.EMPLOYER)).willReturn(Optional.of(SelectionFixtures.member(WorkApplicantRows.EMPLOYER, MemberRole.EMPLOYER)));
		given(repository.findOwnedPosting(WorkApplicantRows.EMPLOYER, WorkApplicantRows.POSTING)).willReturn(Optional.of(WorkApplicantRows.POSTING));
		given(repository.findOwnedSchedule(WorkApplicantRows.EMPLOYER, WorkApplicantRows.POSTING, WorkApplicantRows.SCHEDULE))
			.willReturn(Optional.of(WorkApplicantRows.schedule("CLOSED", 3)));
		var row = WorkApplicantRows.row(v -> { v.put("applicationStatus", "NOT_SELECTED"); v.put("displayStatus", "NOT_SELECTED");
			v.put("notSelectedReasonCode", "WORK_CANCELLED"); });
		given(repository.findCurrent(anyLong(), anyLong(), anyLong(), anyString(), any(), any(), anyInt())).willReturn(List.of(row));
		given(repository.findCurrentOwned(anyLong(), anyLong(), anyLong(), anyLong())).willReturn(Optional.of(row));
		var page = service.list(WorkApplicantRows.EMPLOYER, WorkApplicantRows.POSTING, WorkApplicantRows.SCHEDULE, null, null, null);
		assertThat(page.items()).hasSize(1);
		assertThat(page.items().getFirst().notSelectedReasonCode()).isEqualTo("WORK_CANCELLED");
		var detail = service.detail(WorkApplicantRows.EMPLOYER, WorkApplicantRows.POSTING, WorkApplicantRows.SCHEDULE, 501);
		assertThat(detail.notSelectedReasonCode()).isEqualTo("WORK_CANCELLED");
	}
}
