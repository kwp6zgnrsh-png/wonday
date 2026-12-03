package com.wonday.farm.job.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.job.dto.CreateJobPostingRequest;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.exception.JobPostingException;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.job.testsupport.JobPostingFixtures;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

// 공고 등록 저장과 세 조회(고용주 본인 목록·근로자 목록·상세)의 workGroupId. 실제 서비스·엔티티, 저장소는 mock.
// 서비스를 new로 만들었으므로 @Valid는 적용되지 않는다. 직접 호출 시 서비스 자체 검사(WorkGroupValidator)를 본다.
// mock 저장소는 실제 INSERT·컬럼 값·SQL 조회 결과를 증명하지 않는다.
@DisplayName("공고 등록·조회의 작업군")
class JobPostingWorkGroupServiceTest {
	private static final long EMPLOYER_ID = 10L, WORKER_ID = 20L;
	private final MemberRepository members = mock(MemberRepository.class);
	private final JobPostingRepository postings = mock(JobPostingRepository.class);
	private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
	private Member employer;

	private static Member member(long id, MemberRole role) {
		var member = new Member("member-" + id, "hash-" + id, "회원 " + id, role);
		ReflectionTestUtils.setField(member, "id", id);
		return member;
	}

	private static CreateJobPostingRequest withGroup(String workGroupId) {
		var r = JobPostingFixtures.request("GMT+9", JobPostingFixtures.defaultSchedule());
		return new CreateJobPostingRequest(r.title(), r.description(), r.cropCode(), r.workTypeCode(), r.workLocation(),
			r.latitude(), r.longitude(), r.timeZone(), r.headcount(), r.dailyWage(), r.schedules(), workGroupId, r.provinceCode(), r.districtCode());
	}

	@BeforeEach
	void employerExists() {
		employer = member(EMPLOYER_ID, MemberRole.EMPLOYER);
		given(members.findById(EMPLOYER_ID)).willReturn(Optional.of(employer));
		given(members.findById(WORKER_ID)).willReturn(Optional.of(member(WORKER_ID, MemberRole.WORKER)));
		given(postings.save(any())).willAnswer(call -> {
			JobPosting posting = call.getArgument(0);
			ReflectionTestUtils.setField(posting, "id", 77L);
			return posting;
		});
	}

	@Nested
	@DisplayName("등록 저장")
	class Create {
		private final JobPostingService service = new JobPostingService(members, postings, schedules);

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {"OPEN_FIELD_HARVEST", "OPEN_FIELD_TRANSPLANTING", "OPEN_FIELD_PESTICIDE_SPRAYING",
			"FACILITY_HARVEST", "FACILITY_TRANSPLANTING", "FACILITY_PESTICIDE_SPRAYING"})
		@DisplayName("요청한 작업군을 그대로 저장하고 작목·작업 코드·좌표 등 다른 조건은 유지")
		void storesRequestedGroup(String value) {
			var request = withGroup(value);
			service.create(EMPLOYER_ID, request);

			var saved = ArgumentCaptor.forClass(JobPosting.class);
			verify(postings).save(saved.capture());
			var posting = saved.getValue();
			assertThat(posting.getWorkGroupId()).isEqualTo(value);
			assertThat(posting.getCropCode()).isEqualTo(request.cropCode());
			assertThat(posting.getWorkTypeCode()).isEqualTo(request.workTypeCode());
			assertThat(posting.getLatitude()).isEqualByComparingTo(request.latitude());
			assertThat(posting.getLongitude()).isEqualByComparingTo(request.longitude());
			assertThat(posting.getWorkLocation()).isEqualTo(request.workLocation());
			assertThat(posting.getTimeZone()).isEqualTo("GMT+9");
		}

		@Test
		@DisplayName("작목·작업 코드에서 작업군을 추론하지 않음: 같은 코드라도 요청값(시설 농약 살포)을 저장")
		void doesNotInferFromCodes() {
			service.create(EMPLOYER_ID, withGroup("FACILITY_PESTICIDE_SPRAYING"));
			var saved = ArgumentCaptor.forClass(JobPosting.class);
			verify(postings).save(saved.capture());
			assertThat(saved.getValue().getWorkGroupId()).isEqualTo("FACILITY_PESTICIDE_SPRAYING");
		}

		@ParameterizedTest(name = "[{0}]")
		@NullSource
		@ValueSource(strings = {"", " ", "open_field_harvest", " OPEN_FIELD_HARVEST", "OPEN_FIELD_HARVEST ", "UNKNOWN"})
		@DisplayName("서비스 직접 호출: 잘못된 작업군 → INVALID_WORK_GROUP, 공고·일정 저장 없음")
		void directCallRejectsInvalid(String value) {
			assertThatThrownBy(() -> service.create(EMPLOYER_ID, withGroup(value)))
				.isInstanceOfSatisfying(JobPostingException.class, e -> {
					assertThat(e.code()).isEqualTo("INVALID_WORK_GROUP");
					assertThat(e.field()).isEqualTo("workGroupId");
				});
			verify(postings, never()).save(any());
			verify(schedules, never()).saveAll(any());
		}
	}

	@Nested
	@DisplayName("조회")
	class Query {
		private static final Instant NOW = Instant.parse("2026-11-25T00:00:00Z");
		private JobPosting grouped, legacy;
		private WorkSchedule groupedDate, legacyDate;

		@BeforeEach
		void postingsExist() {
			grouped = new JobPosting(employer, withGroup("FACILITY_TRANSPLANTING"));
			ReflectionTestUtils.setField(grouped, "id", 2L);
			legacy = new JobPosting(employer, withGroup("OPEN_FIELD_HARVEST"));
			ReflectionTestUtils.setField(legacy, "id", 1L);
			// V16 이전 공고: 작업군 컬럼이 null인 기존 행을 표현한다.
			ReflectionTestUtils.setField(legacy, "workGroupId", null);
			groupedDate = date(grouped, 21L, "2026-12-01");
			legacyDate = date(legacy, 11L, "2026-12-02");
		}

		private WorkSchedule date(JobPosting posting, long id, String day) {
			var schedule = new WorkSchedule(posting, JobPostingFixtures.schedule(day, day + "T08:00", day + "T16:00", null, null));
			ReflectionTestUtils.setField(schedule, "id", id);
			return schedule;
		}

		@Test
		@DisplayName("고용주 본인 목록: 저장된 작업군 반환, 기존 null은 null, 조회 중 저장·변경 없음")
		void mine() {
			given(postings.findByEmployer_IdOrderByIdDesc(EMPLOYER_ID)).willReturn(List.of(grouped, legacy));
			given(schedules.findOwnedSchedules(EMPLOYER_ID)).willReturn(List.of(groupedDate, legacyDate));
			given(schedules.countOwnedSchedules(EMPLOYER_ID)).willReturn(List.of());

			var response = new JobPostingQueryService(members, postings, schedules).findMine(EMPLOYER_ID);

			assertThat(response.jobPostings()).extracting(p -> p.jobPostingId(), p -> p.workGroupId())
				.containsExactly(org.assertj.core.groups.Tuple.tuple(2L, "FACILITY_TRANSPLANTING"), org.assertj.core.groups.Tuple.tuple(1L, null));
			assertThat(legacy.getWorkGroupId()).isNull();
			assertNoWrites();
			var json = JsonMapper.builder().build().writeValueAsString(response);
			assertThat(json).contains("\"workGroupId\":null").contains("\"workGroupId\":\"FACILITY_TRANSPLANTING\"");
			assertThat(json).doesNotContain("member-10").doesNotContain("hash-10").doesNotContain("회원 10");
		}

		@Test
		@DisplayName("근로자 목록·상세: 같은 저장값 반환, 기존 null은 null, 고용주 개인정보 미노출, 저장·변경 없음")
		void worker() {
			given(postings.findRecruitmentCandidates(any(), any(), any(), any())).willReturn(List.of(grouped, legacy));
			given(schedules.findForWorkerPostings(anyCollection())).willReturn(List.of(groupedDate, legacyDate));
			given(postings.findById(2L)).willReturn(Optional.of(grouped));
			given(postings.findById(1L)).willReturn(Optional.of(legacy));
			var service = new WorkerJobPostingQueryService(members, postings, schedules, new AgriculturalCodeCatalog(),
				Clock.fixed(NOW, ZoneOffset.UTC));

			var list = service.list(WORKER_ID, 0, 10);
			assertThat(list.jobPostings()).extracting(p -> p.jobPostingId(), p -> p.workGroupId())
				.containsExactly(org.assertj.core.groups.Tuple.tuple(2L, "FACILITY_TRANSPLANTING"), org.assertj.core.groups.Tuple.tuple(1L, null));

			given(schedules.findForWorkerPostings(List.of(2L))).willReturn(List.of(groupedDate));
			given(schedules.findForWorkerPostings(List.of(1L))).willReturn(List.of(legacyDate));
			var detail = service.detail(WORKER_ID, 2L);
			var legacyDetail = service.detail(WORKER_ID, 1L);
			assertThat(detail.workGroupId()).isEqualTo("FACILITY_TRANSPLANTING");
			assertThat(legacyDetail.workGroupId()).isNull();
			assertThat(legacy.getWorkGroupId()).isNull();
			assertNoWrites();

			var mapper = JsonMapper.builder().build();
			for (Object response : List.of(list, detail, legacyDetail)) {
				var json = mapper.writeValueAsString(response);
				assertThat(json).contains("\"workGroupId\":");
				assertThat(json).doesNotContain("member-10").doesNotContain("hash-10").doesNotContain("회원 10")
					.doesNotContain("employer");
			}
		}

		private void assertNoWrites() {
			verify(postings, never()).save(any());
			verify(postings, never()).saveAll(any());
			verify(schedules, never()).save(any());
			verify(schedules, never()).saveAll(any());
		}
	}
}
