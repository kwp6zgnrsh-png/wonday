package com.wonday.farm.job.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.LongStream;

import com.wonday.farm.job.dto.CreateJobPostingRequest;
import com.wonday.farm.job.dto.WorkerJobPostingResponse;
import com.wonday.farm.job.dto.WorkerJobPostingsResponse;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.exception.WorkerJobPostingException;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

// 검색이 있는 근로자 공고 목록 서비스 단위 테스트(검증자 작성, 2026-12-03). 저장소는 mock이다.
// Specification은 실행되지 않으므로 후보는 "DB가 돌려준 묶음"을 흉내 낸다. 실제 SQL 결과는 미검증이다.
@DisplayName("근로자 공고 서버 검색 서비스")
class WorkerJobPostingSearchServiceTest {
	private static final long WORKER_ID = 5L;
	private static final Instant NOW = Instant.parse("2026-11-25T00:00:00Z"); // GMT+9 09:00
	private final MemberRepository members = mock(MemberRepository.class);
	private final JobPostingRepository postings = mock(JobPostingRepository.class);
	private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
	private final AgriculturalCodeCatalog codes = new AgriculturalCodeCatalog();
	private final List<JobPosting> candidates = new ArrayList<>();
	private final List<WorkSchedule> rows = new ArrayList<>();
	private final Map<Long, Long> counts = new HashMap<>();
	private final List<PageRequest> pages = new ArrayList<>();

	private record Count(Long id, long count) implements WorkScheduleRepository.OccupyingCount {
		@Override public Long getWorkScheduleId() { return id; }
		@Override public long getConfirmedCount() { return count; }
	}

	@BeforeEach
	@SuppressWarnings("unchecked")
	void repositories() {
		role(MemberRole.WORKER);
		given(postings.findAll(any(Specification.class), any(PageRequest.class))).willAnswer(call -> {
			PageRequest page = call.getArgument(1);
			int from = pages.size() * page.getPageSize();
			pages.add(page);
			var sorted = candidates.stream().sorted(Comparator.comparing(JobPosting::getId).reversed()).toList();
			return new PageImpl<>(sorted.subList(Math.min(from, sorted.size()), Math.min(from + page.getPageSize(), sorted.size())));
		});
		given(postings.findById(anyLong())).willAnswer(call -> candidates.stream().filter(p -> p.getId().equals(call.getArgument(0))).findFirst());
		given(schedules.findForWorkerPostings(anyCollection())).willAnswer(call -> {
			Collection<Long> ids = call.getArgument(0);
			return rows.stream().filter(r -> ids.contains(r.getJobPosting().getId())).toList();
		});
		given(schedules.countWorkerScheduleAssignments(anyCollection())).willAnswer(call -> {
			Collection<Long> ids = call.getArgument(0);
			return ids.stream().filter(counts::containsKey)
				.map(id -> (WorkScheduleRepository.OccupyingCount) new Count(id, counts.get(id))).toList();
		});
		given(schedules.findWorkerApplications(anyLong(), anyCollection())).willReturn(List.of());
	}

	private void role(MemberRole role) {
		given(members.findById(WORKER_ID)).willReturn(Optional.of(new Member("w", "h", "가상", role)));
	}

	private WorkerJobPostingQueryService service() {
		return new WorkerJobPostingQueryService(members, postings, schedules, codes, Clock.fixed(NOW, ZoneOffset.UTC));
	}

	private static JobPostingSearch search(List<String> dates, String a, String b) {
		return JobPostingSearch.parse(null, null, null, dates, a, b, null);
	}

	private JobPosting posting(long id) {
		var posting = new JobPosting(new Member("e" + id, "h", "고용주", MemberRole.EMPLOYER), new CreateJobPostingRequest("공고 " + id, "설명",
			"VC02100100100102", null, "작업지", new BigDecimal("37.1"), new BigDecimal("127.1"), "GMT+9", 2, 120000L, List.of(), "OPEN_FIELD_HARVEST"));
		ReflectionTestUtils.setField(posting, "id", id);
		candidates.add(posting);
		return posting;
	}

	private WorkSchedule row(long id, JobPosting posting, String date, String start, String end) {
		var row = new WorkSchedule(posting, new CreateJobPostingRequest.Schedule(LocalDate.parse(date),
			LocalDateTime.parse(start), LocalDateTime.parse(end), null, null));
		ReflectionTestUtils.setField(row, "id", id);
		ReflectionTestUtils.setField(row, "status", WorkSchedule.Status.OPEN);
		rows.add(row);
		return row;
	}

	private WorkSchedule day(long id, JobPosting posting, String date) { return row(id, posting, date, date + "T09:00", date + "T18:00"); }

	private static List<Long> ids(WorkerJobPostingsResponse response) {
		return response.jobPostings().stream().map(WorkerJobPostingsResponse.Posting::jobPostingId).toList();
	}

	@Test
	@DisplayName("날짜와 시간을 서로 다른 일정이 나눠 만족하는 공고는 제외한다")
	void sameScheduleOnly() {
		var split = posting(1);
		row(11, split, "2026-12-20", "2026-12-20T06:00", "2026-12-20T18:00");
		row(12, split, "2026-12-21", "2026-12-21T10:00", "2026-12-21T17:00");
		var both = posting(2);
		row(21, both, "2026-12-20", "2026-12-20T10:00", "2026-12-20T17:00");

		assertThat(ids(service().list(WORKER_ID, 0, 20, search(List.of("2026-12-20"), "09:00", "18:00")))).containsExactly(2L);
	}

	@Test
	@DisplayName("목록에는 일치한 날짜만, 상세에는 전체 일정이 나온다")
	void matchingDatesOnlyInList() {
		var p = posting(1);
		day(11, p, "2026-12-20");
		day(12, p, "2026-12-21");
		day(13, p, "2026-12-22");

		var listed = service().list(WORKER_ID, 0, 20, search(List.of("2026-12-20", "2026-12-22"), null, null)).jobPostings().getFirst();

		assertThat(listed.recruitingWorkDates()).containsExactly(LocalDate.parse("2026-12-20"), LocalDate.parse("2026-12-22"));
		assertThat(listed.recruitingSchedules()).extracting(WorkerJobPostingsResponse.RecruitingSchedule::workScheduleId).containsExactly(11L, 13L);
		assertThat(service().detail(WORKER_ID, 1).schedules()).extracting(WorkerJobPostingResponse.Schedule::workScheduleId).containsExactly(11L, 12L, 13L);
	}

	@Test
	@DisplayName("서버 시각 기준 이미 시작했거나 모집 중이 아닌 일정은 조건이 맞아도 제외한다")
	void serverClockAndOpenOnly() {
		var p = posting(1);
		row(11, p, "2026-11-25", "2026-11-25T09:00", "2026-11-25T18:00"); // 지금과 같은 시각 = 시작됨
		for (var status : List.of(WorkSchedule.Status.PAUSED, WorkSchedule.Status.CLOSED, WorkSchedule.Status.REMOVED))
			ReflectionTestUtils.setField(row(20 + status.ordinal(), p, "2026-11-25", "2026-11-25T15:00", "2026-11-25T18:00"), "status", status);
		var next = posting(2);
		row(31, next, "2026-11-25", "2026-11-25T09:00:01", "2026-11-25T18:00");

		assertThat(ids(service().list(WORKER_ID, 0, 20, search(List.of("2026-11-25"), null, null)))).containsExactly(2L);
	}

	@Test
	@DisplayName("정원이 찬 공고도 검색되고 지원 불가로 표시된다")
	void fullPostingStays() {
		var p = posting(1);
		day(11, p, "2026-12-20");
		counts.put(11L, 2L);

		var found = service().list(WORKER_ID, 0, 20, search(List.of("2026-12-20"), null, null)).jobPostings().getFirst().recruitingSchedules().getFirst();

		assertThat(found.canApply()).isFalse();
		assertThat(found.unavailableReason()).isEqualTo("CAPACITY_FULL");
	}

	@Test
	@DisplayName("페이지와 hasNext는 조건에 맞는 공고만 세어 만든다")
	void pagingAfterFiltering() {
		// 1~250 중 짝수 ID만 일치: 125건. 후보 묶음(100개)을 넘어서도 이어서 찾는다.
		LongStream.rangeClosed(1, 250).forEach(id -> day(id * 10, posting(id), id % 2 == 0 ? "2026-12-20" : "2026-12-21"));
		var s = search(List.of("2026-12-20"), null, null);

		var first = service().list(WORKER_ID, 0, 20, s);
		pages.clear();
		var last = service().list(WORKER_ID, 6, 20, s);
		pages.clear();
		var exact = service().list(WORKER_ID, 4, 25, s);
		pages.clear();
		var beyond = service().list(WORKER_ID, 9, 20, s);

		assertThat(ids(first)).startsWith(250L, 248L).hasSize(20).endsWith(212L);
		assertThat(first.hasNext()).isTrue();
		assertThat(ids(last)).containsExactly(10L, 8L, 6L, 4L, 2L);
		assertThat(last.hasNext()).isFalse();
		assertThat(ids(exact)).hasSize(25).endsWith(2L);
		assertThat(exact.hasNext()).isFalse();
		assertThat(ids(beyond)).isEmpty();
		assertThat(beyond.hasNext()).isFalse();
	}

	@Test
	@DisplayName("후보는 ID 내림차순 100개씩 요청한다")
	void candidateOrder() {
		day(11, posting(1), "2026-12-20");

		service().list(WORKER_ID, 0, 20, search(List.of("2026-12-20"), null, null));

		assertThat(pages).containsExactly(PageRequest.of(0, 100, Sort.by(Sort.Direction.DESC, "id")));
		verify(postings, never()).findRecruitmentCandidates(any(), any(), any(), any());
	}

	@Test
	@DisplayName("조건이 없으면 기존 조회 경로를 그대로 쓴다")
	@SuppressWarnings("unchecked")
	void inactiveUsesExistingQuery() {
		given(postings.findRecruitmentCandidates(any(), any(), any(), any())).willReturn(List.of());

		service().list(WORKER_ID, 0, 20, JobPostingSearch.empty());

		verify(postings, times(1)).findRecruitmentCandidates(any(), eq(WorkSchedule.Status.OPEN), any(), eq(PageRequest.of(0, 100)));
		verify(postings, never()).findAll(any(Specification.class), any(PageRequest.class));
	}

	@Test
	@DisplayName("없는 품목 코드는 400이고 공고를 조회하지 않는다")
	void unknownCrop() {
		var s = JobPostingSearch.parse(null, List.of("NOPE"), null, null, null, null, null);

		assertThatThrownBy(() -> service().list(WORKER_ID, 0, 20, s)).isInstanceOfSatisfying(WorkerJobPostingException.class, e -> {
			assertThat(e.status().value()).isEqualTo(400);
			assertThat(e.field()).isEqualTo("cropCodes");
		});
		verifyNoInteractions(postings, schedules);
	}

	@Test
	@DisplayName("검색이 있어도 페이지 범위와 근로자 역할을 먼저 확인한다")
	void pagingAndRole() {
		var s = search(List.of("2026-12-20"), null, null);
		for (int[] bad : new int[][] {{-1, 20}, {0, 0}, {0, 101}})
			assertThatThrownBy(() -> service().list(WORKER_ID, bad[0], bad[1], s)).isInstanceOfSatisfying(WorkerJobPostingException.class,
				e -> assertThat(e.code()).isEqualTo("INVALID_PAGINATION"));
		role(MemberRole.EMPLOYER);
		assertThatThrownBy(() -> service().list(WORKER_ID, 0, 20, s)).isInstanceOf(AccessDeniedException.class);
		verifyNoInteractions(postings, schedules);
	}
}
