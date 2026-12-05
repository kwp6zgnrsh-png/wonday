package com.wonday.farm.job.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.wonday.farm.application.testsupport.ApplicationTestData;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.exception.WorkerJobPostingException;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;

// 근로자 홈 월별 캘린더 집계 단위 테스트(검증자 작성, 2026-12-04).
// Repository·코드 목록은 mock, 엔티티는 mock 행이다. 후보 Specification은 Criteria mock으로 구성만 확인한다.
// 실제 SQL·EXISTS 결과·지역 코드가 없는 공고의 실제 DB 제외는 실행하지 않는다(JobPostingSearchRulesTest·통합 범위).
@DisplayName("근로자 홈 월별 캘린더 집계 (Repository mock, 고정 Clock)")
class WorkerHomeCalendarTest {
	private static final long WORKER = 5L;
	// 2026-12-10T00:00Z = GMT+9 2026-12-10 09:00
	private static final Instant NOW = Instant.parse("2026-12-10T00:00:00Z");
	private final MemberRepository members = mock(MemberRepository.class);
	private final JobPostingRepository postings = mock(JobPostingRepository.class);
	private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
	private final AgriculturalCodeCatalog codes = mock(AgriculturalCodeCatalog.class);
	private final List<List<JobPosting>> batches = new ArrayList<>();
	private final List<WorkSchedule> rows = new ArrayList<>();

	private WorkerJobPostingQueryService service(Instant now) {
		return new WorkerJobPostingQueryService(members, postings, schedules, codes, Clock.fixed(now, ZoneOffset.UTC));
	}

	@BeforeEach
	@SuppressWarnings("unchecked")
	void worker() {
		when(members.findById(WORKER)).thenReturn(Optional.of(ApplicationTestData.member(WORKER, MemberRole.WORKER)));
		when(codes.cropName(anyString())).thenReturn("가상 품목");
		when(postings.findAll(any(Specification.class), any(Pageable.class))).thenAnswer(i -> {
			int call = (int) org.mockito.Mockito.mockingDetails(postings).getInvocations().stream().filter(x -> x.getMethod().getName().equals("findAll")).count();
			return new PageImpl<>(call <= batches.size() ? batches.get(call - 1) : List.of());
		});
		when(schedules.findForWorkerPostings(anyList())).thenAnswer(i -> {
			List<Long> ids = i.getArgument(0);
			return rows.stream().filter(s -> ids.contains(s.getJobPosting().getId())).toList();
		});
	}

	private static JobPosting posting(long id, String zone) {
		var p = mock(JobPosting.class);
		when(p.getId()).thenReturn(id);
		when(p.getTimeZone()).thenReturn(zone);
		return p;
	}

	private WorkSchedule date(JobPosting p, String day, String startLocal, WorkSchedule.Status status) {
		var s = mock(WorkSchedule.class);
		when(s.getJobPosting()).thenReturn(p);
		when(s.getWorkDate()).thenReturn(LocalDate.parse(day));
		when(s.getPlannedStartAt()).thenReturn(startLocal == null ? null : LocalDateTime.parse(startLocal));
		when(s.getPlannedEndAt()).thenReturn(startLocal == null ? null : LocalDateTime.parse(startLocal).plusHours(8));
		when(s.getStatus()).thenReturn(status);
		rows.add(s);
		return s;
	}

	private WorkSchedule open(JobPosting p, String day) { return date(p, day, day + "T09:00", WorkSchedule.Status.OPEN); }

	private static long count(WorkerJobPostingQueryService.CalendarMonth m, String day) {
		return m.days().stream().filter(d -> d.workDate().equals(LocalDate.parse(day))).findFirst().orElseThrow().postingCount();
	}

	private static void invalid(String field, org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOfSatisfying(WorkerJobPostingException.class, e -> {
			assertThat(e.status().value()).isEqualTo(400);
			assertThat(e.code()).isEqualTo("INVALID_SEARCH");
			assertThat(e.field()).isEqualTo(field);
		});
	}

	@Test
	@DisplayName("같은 날짜·같은 공고는 1건, 이달 공고 수는 날짜 간 중복 없이, 시작 전 OPEN만 포함")
	void dedupe() {
		var a = posting(30, "GMT+9"); var b = posting(20, "GMT+9");
		batches.add(List.of(a, b));
		open(a, "2026-12-20"); date(a, "2026-12-20", "2026-12-20T13:00", WorkSchedule.Status.OPEN); open(a, "2026-12-21");
		open(b, "2026-12-20");
		var m = service(NOW).calendar(WORKER, "2026-12", JobPostingSearch.empty());
		assertThat(count(m, "2026-12-20")).isEqualTo(2);
		assertThat(count(m, "2026-12-21")).isEqualTo(1);
		assertThat(m.postingCount()).isEqualTo(2);
		assertThat(m.days()).hasSize(31);
		assertThat(m.days().stream().mapToLong(WorkerJobPostingQueryService.CalendarDay::postingCount).sum()).isEqualTo(3);
		assertThat(m.month()).isEqualTo("2026-12");
		assertThat(m.asOf()).isEqualTo(OffsetDateTime.parse("2026-12-10T00:00:00Z"));
	}

	@Test
	@DisplayName("정원이 찬 날짜도 포함: 확정 인원 조회를 하지 않음")
	void fullCapacityIncluded() {
		var a = posting(30, "GMT+9"); batches.add(List.of(a)); open(a, "2026-12-20");
		var m = service(NOW).calendar(WORKER, "2026-12", JobPostingSearch.empty());
		assertThat(count(m, "2026-12-20")).isEqualTo(1);
		verify(schedules, never()).countWorkerScheduleAssignments(anyList());
	}

	@Test
	@DisplayName("이미 시작(정각 포함)·마감·일시중단·취소·시간대 없음/잘못됨·시작 시각 없음·다른 달은 제외")
	void exclusions() {
		JobPosting a = posting(30, "GMT+9"), none = posting(29, null), bad = posting(28, "Mars/Base"), blank = posting(27, " ");
		batches.add(List.of(a, none, bad, blank));
		date(a, "2026-12-10", "2026-12-10T09:00", WorkSchedule.Status.OPEN); // 정확히 시작 시각
		date(a, "2026-12-09", "2026-12-09T09:00", WorkSchedule.Status.OPEN); // 이미 시작
		date(a, "2026-12-11", "2026-12-11T09:00", WorkSchedule.Status.CLOSED);
		date(a, "2026-12-12", "2026-12-12T09:00", WorkSchedule.Status.PAUSED);
		date(a, "2026-12-13", "2026-12-13T09:00", WorkSchedule.Status.REMOVED);
		date(a, "2026-12-14", null, WorkSchedule.Status.OPEN);
		open(a, "2027-01-02"); // 다른 달(저장소가 돌려줘도 제외)
		open(none, "2026-12-20"); open(bad, "2026-12-20"); open(blank, "2026-12-20");
		date(a, "2026-12-10", "2026-12-10T09:00:01", WorkSchedule.Status.OPEN); // 1초 뒤 시작은 포함
		var m = service(NOW).calendar(WORKER, "2026-12", JobPostingSearch.empty());
		assertThat(m.days().stream().filter(d -> d.postingCount() > 0).map(d -> d.workDate().toString())).containsExactly("2026-12-10");
		assertThat(m.postingCount()).isEqualTo(1);
	}

	@Test
	@DisplayName("일광절약 전환으로 시작 시각이 없거나 두 개인 일정은 제외")
	void dstGapAndOverlap() {
		var ny = posting(30, "America/New_York");
		date(ny, "2027-03-14", "2027-03-14T02:30", WorkSchedule.Status.OPEN); // 존재하지 않는 시각
		date(ny, "2027-11-07", "2027-11-07T01:30", WorkSchedule.Status.OPEN); // 두 번 있는 시각
		open(ny, "2027-03-15");
		batches.add(List.of(ny)); batches.add(List.of(ny));
		var march = service(NOW).calendar(WORKER, "2027-03", JobPostingSearch.empty());
		assertThat(march.postingCount()).isEqualTo(1);
		assertThat(count(march, "2027-03-14")).isZero();
		assertThat(count(march, "2027-03-15")).isEqualTo(1);
		assertThat(service(NOW).calendar(WORKER, "2027-11", JobPostingSearch.empty()).postingCount()).isZero();
	}

	@ParameterizedTest(name = "{0}은 {1}일")
	@CsvSource({"2028-02,29", "2026-02,28", "2026-04,30", "2026-12,31", "2100-02,28", "2000-02,29"})
	@DisplayName("월 길이·윤년: 그 달의 날짜만 빠짐없이 순서대로")
	void monthLength(String month, int days) {
		var m = service(NOW).calendar(WORKER, month, JobPostingSearch.empty());
		assertThat(m.days()).hasSize(days);
		assertThat(m.days().getFirst().workDate()).isEqualTo(LocalDate.parse(month + "-01"));
		assertThat(m.days().getLast().workDate().getDayOfMonth()).isEqualTo(days);
		assertThat(m.days()).allMatch(d -> d.postingCount() == 0);
		assertThat(m.postingCount()).isZero();
	}

	@Test
	@DisplayName("월 경계: 말일과 다음 달 1일은 각자 달에만 집계")
	void monthBoundary() {
		var a = posting(30, "GMT+9"); open(a, "2026-12-31"); open(a, "2027-01-01");
		batches.add(List.of(a)); batches.add(List.of(a));
		var dec = service(NOW).calendar(WORKER, "2026-12", JobPostingSearch.empty());
		var jan = service(NOW).calendar(WORKER, "2027-01", JobPostingSearch.empty());
		assertThat(count(dec, "2026-12-31")).isEqualTo(1); assertThat(dec.postingCount()).isEqualTo(1);
		assertThat(count(jan, "2027-01-01")).isEqualTo(1); assertThat(jan.postingCount()).isEqualTo(1);
	}

	@ParameterizedTest(name = "잘못된 월 \"{0}\" → 400 month, 후보 조회 없음")
	@NullSource
	@ValueSource(strings = {"", "2026-1", "2026-13", "2026-00", "0000-01", "26-12", "2026-12-01", "2026/12", "２０２６-12", "+2026-12"})
	void invalidMonth(String month) {
		invalid("month", () -> service(NOW).calendar(WORKER, month, JobPostingSearch.empty()));
		verifyNoInteractions(postings, schedules);
	}

	@Test
	@DisplayName("모르는 품목 코드는 400 cropCodes, 근로자가 아니면 거절")
	void cropAndRole() {
		when(codes.cropName("ZZ")).thenReturn(null);
		invalid("cropCodes", () -> service(NOW).calendar(WORKER, "2026-12", JobPostingSearch.parse(null, List.of("ZZ"), null, null, null, null, null)));
		when(members.findById(6L)).thenReturn(Optional.of(ApplicationTestData.member(6L, MemberRole.EMPLOYER)));
		assertThatThrownBy(() -> service(NOW).calendar(6L, "2026-12", JobPostingSearch.empty())).isInstanceOf(AccessDeniedException.class);
		verifyNoInteractions(postings, schedules);
	}

	@Test
	@DisplayName("후보는 100개 단위로 ID 커서를 이어 끝까지 읽어 전체 집계(첫 페이지만 세지 않음)")
	void readsAllBatches() {
		var first = new ArrayList<JobPosting>();
		for (long id = 300; id > 200; id--) first.add(posting(id, "GMT+9"));
		var tail = posting(150, "GMT+9");
		batches.add(first); batches.add(List.of(tail));
		open(first.get(99), "2026-12-20"); open(tail, "2026-12-20");
		var m = service(NOW).calendar(WORKER, "2026-12", JobPostingSearch.empty());
		assertThat(count(m, "2026-12-20")).isEqualTo(2);
		verify(postings, times(2)).findAll(any(Specification.class), any(Pageable.class));
	}

	@Test
	@DisplayName("후보 조건: 저장·선택한 지역·품목·작업군 + 그 달 전체 날짜만, 시간·검색어 조건 없음")
	@SuppressWarnings({"unchecked", "rawtypes"})
	void candidateSpecification() {
		var search = JobPostingSearch.parse(List.of("11", "41110"), List.of("A1"), List.of("OPEN_FIELD_HARVEST"), null, null, null, null);
		service(NOW).calendar(WORKER, "2026-02", search);
		ArgumentCaptor<Specification<JobPosting>> spec = ArgumentCaptor.forClass(Specification.class);
		verify(postings).findAll(spec.capture(), any(Pageable.class));
		Root<JobPosting> root = mock(Root.class, RETURNS_DEEP_STUBS); Root<WorkSchedule> schedule = mock(Root.class, RETURNS_DEEP_STUBS);
		CriteriaQuery<?> query = mock(CriteriaQuery.class); CriteriaBuilder cb = mock(org.hibernate.query.criteria.HibernateCriteriaBuilder.class); Subquery<Long> sub = mock(Subquery.class);
		Path<Object> crop = mock(Path.class), group = mock(Path.class), province = mock(Path.class), district = mock(Path.class), workDate = mock(Path.class);
		when(root.get("cropCode")).thenReturn(crop); when(root.get("workGroupId")).thenReturn(group);
		when(root.get("provinceCode")).thenReturn(province); when(root.get("districtCode")).thenReturn(district);
		when(schedule.get("workDate")).thenReturn(workDate);
		when(query.subquery(Long.class)).thenReturn(sub); when(sub.from(WorkSchedule.class)).thenReturn(schedule); when(sub.select(any())).thenReturn(sub);
		org.mockito.Mockito.clearInvocations(root, schedule);
		spec.getValue().toPredicate(root, (CriteriaQuery) query, cb);
		verify(crop).in(Set.of("A1"));
		verify(group).in(Set.of("OPEN_FIELD_HARVEST"));
		verify(cb).equal(province, "11");
		verify(district).in(com.wonday.farm.reference.SearchRegionCatalog.coveredDistricts("41110"));
		ArgumentCaptor<java.util.Collection<?>> days = ArgumentCaptor.forClass(java.util.Collection.class);
		verify(workDate).in(days.capture());
		assertThat(new ArrayList<Object>(days.getValue())).hasSize(28).contains(LocalDate.parse("2026-02-01"), LocalDate.parse("2026-02-28")).doesNotContain(LocalDate.parse("2026-03-01"));
		for (String n : List.of("title", "description")) verify(root, never()).get(n);
		// 주소 접근은 지역 보조 조건에만 필요하다. 검색어와 시각 조건 부재 검증은 유지한다.
		verify(root).get("workLocation");
		verify(cb).isNull(province); verify(cb).isNull(district);
		verify((org.hibernate.query.criteria.HibernateCriteriaBuilder) cb)
			.collate(any(), org.mockito.ArgumentMatchers.eq("utf8mb4_0900_bin"));
		verify(cb, never()).lower(any());
		verify(cb, never()).locate(any(), anyString());
		verify(schedule, never()).get("plannedEndAt");
		verify(schedule).get("plannedStartAt");
	}
}
