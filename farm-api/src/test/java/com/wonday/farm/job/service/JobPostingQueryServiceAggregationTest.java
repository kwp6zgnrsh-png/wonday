package com.wonday.farm.job.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.job.dto.CreateJobPostingRequest;
import com.wonday.farm.job.dto.MyJobPostingsResponse;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

// 검증자 추가(2026-12-01 farm-employer-jobs): 고용주 내 공고 집계·모집 여부의 서비스 조합 단위 테스트.
// 저장소는 mock이다. 실제 MySQL의 DISTINCT·JOIN·표시 상태 계산 결과는 여기서 증명하지 않는다(SQL 문자열 선언은
// EmployerJobAggregationQueryDeclarationTest, 실제 실행은 통합 검증 대상).
@DisplayName("고용주 내 공고 집계·모집 여부 (고정 Clock, 저장소 mock)")
class JobPostingQueryServiceAggregationTest {
	private static final long EMPLOYER_ID = 10L;
	// 2026-12-10T00:00Z = 서울 09:00
	private static final Instant NOW = Instant.parse("2026-12-10T00:00:00Z");

	private final MemberRepository members = mock(MemberRepository.class);
	private final JobPostingRepository postings = mock(JobPostingRepository.class);
	private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
	private final AgriculturalCodeCatalog codes = mock(AgriculturalCodeCatalog.class);
	private final CountingClock clock = new CountingClock(NOW);
	private final JobPostingQueryService service = new JobPostingQueryService(members, postings, schedules, codes, clock);
	private final Member employer = member(EMPLOYER_ID, MemberRole.EMPLOYER);

    @Test
    void mineIncludesMissingAndConfirmedRegionCodes() {
        var legacy = posting(1L, 2, "Asia/Seoul");
        stub(List.of(legacy), List.of());
        assertThat(only(service.findMine(EMPLOYER_ID)).districtCode()).isNull();
        legacy.confirmSearchRegion("41", "41500", LocalDateTime.of(2026, 12, 6, 0, 0));
        var result = only(service.findMine(EMPLOYER_ID));
        assertThat(result.provinceCode()).isEqualTo("41");
        assertThat(result.districtCode()).isEqualTo("41500");
    }

	@Nested
	@DisplayName("모집 중 판정")
	class Recruiting {
		@Test
		@DisplayName("시작 시각 = 서버 현재 시각이면 모집 중 아님, 1나노초 뒤 시작이면 모집 중")
		void startBoundary() {
			JobPosting posting = posting(1L, 2, "Asia/Seoul");
			WorkSchedule atNow = schedule(11L, posting, LocalDateTime.parse("2026-12-10T09:00"));
			WorkSchedule justAfter = schedule(12L, posting, LocalDateTime.parse("2026-12-10T09:00:00.000000001"));
			WorkSchedule before = schedule(13L, posting, LocalDateTime.parse("2026-12-10T08:59:59.999999"));
			stub(List.of(posting), List.of(atNow, justAfter, before));

			var rows = only(service.findMine(EMPLOYER_ID)).schedules();

			assertThat(rows).extracting(MyJobPostingsResponse.Schedule::recruiting).containsExactly(false, true, false);
		}

		@Test
		@DisplayName("저장된 시간대를 사용: 같은 현지 시각도 GMT+9와 UTC에서 결과가 다름")
		void usesStoredTimeZone() {
			JobPosting seoul = posting(1L, 2, "GMT+9");
			JobPosting utc = posting(2L, 2, "UTC");
			// 현지 09:30 → GMT+9는 00:30Z(미래), UTC는 09:30Z(미래). 현지 08:30 → GMT+9는 23:30Z 전날(과거), UTC는 08:30Z(미래)
			stub(List.of(seoul, utc), List.of(schedule(11L, seoul, LocalDateTime.parse("2026-12-10T08:30")),
				schedule(21L, utc, LocalDateTime.parse("2026-12-10T08:30"))));

			var response = service.findMine(EMPLOYER_ID);

			assertThat(posting(response, 1L).recruiting()).isFalse();
			assertThat(posting(response, 2L).recruiting()).isTrue();
		}

		@ParameterizedTest(name = "{0}")
		@EnumSource(value = WorkSchedule.Status.class, names = {"PAUSED", "CLOSED", "REMOVED"})
		@DisplayName("시작 전이라도 OPEN이 아닌 날짜만 있으면 모집 중 아님")
		void nonOpenStatusIsNotRecruiting(WorkSchedule.Status status) {
			JobPosting posting = posting(1L, 2, "Asia/Seoul");
			WorkSchedule future = schedule(11L, posting, LocalDateTime.parse("2026-12-20T09:00"));
			ReflectionTestUtils.setField(future, "status", status);
			stub(List.of(posting), List.of(future));

			var response = service.findMine(EMPLOYER_ID);

			assertThat(only(response).recruiting()).isFalse();
			assertThat(only(response).schedules().getFirst().recruiting()).isFalse();
			assertThat(response.summary().recruitingPostingCount()).isZero();
		}

		@Test
		@DisplayName("정원이 차도(남은 정원 0) 시작 전 OPEN이면 모집 중")
		void fullScheduleStillRecruiting() {
			JobPosting posting = posting(1L, 2, "Asia/Seoul");
			stub(List.of(posting), List.of(schedule(11L, posting, LocalDateTime.parse("2026-12-20T09:00"))));
			given(schedules.countOwnedSchedules(EMPLOYER_ID)).willReturn(List.of(new Counts(11L, 3L, 2L)));

			var row = only(service.findMine(EMPLOYER_ID)).schedules().getFirst();

			assertThat(row.remainingSlots()).isZero();
			assertThat(row.recruiting()).isTrue();
		}

		@ParameterizedTest(name = "[{0}]")
		@ValueSource(strings = {"", "  ", "Mars/Base", "GMT+99", "seoul"})
		@DisplayName("빈·잘못된 시간대는 모집 중으로 추정하지 않음(예외 없이 false)")
		void invalidTimeZone(String zone) {
			JobPosting posting = posting(1L, 2, zone);
			stub(List.of(posting), List.of(schedule(11L, posting, LocalDateTime.parse("2026-12-20T09:00"))));

			assertThat(only(service.findMine(EMPLOYER_ID)).recruiting()).isFalse();
		}

		@Test
		@DisplayName("기존 공고의 null 시간대 → 모집 중 아님, timeZone null 유지")
		void nullTimeZone() {
			JobPosting posting = posting(1L, 2, null);
			stub(List.of(posting), List.of(schedule(11L, posting, LocalDateTime.parse("2026-12-20T09:00"))));

			var p = only(service.findMine(EMPLOYER_ID));

			assertThat(p.recruiting()).isFalse();
			assertThat(p.timeZone()).isNull();
		}

		@Test
		@DisplayName("누락된 시작 시각은 모집 중으로 추정하지 않음")
		void missingStart() {
			JobPosting posting = posting(1L, 2, "Asia/Seoul");
			WorkSchedule schedule = schedule(11L, posting, LocalDateTime.parse("2026-12-20T09:00"));
			ReflectionTestUtils.setField(schedule, "plannedStartAt", null);
			stub(List.of(posting), List.of(schedule));

			assertThat(only(service.findMine(EMPLOYER_ID)).schedules().getFirst().recruiting()).isFalse();
		}

		@Test
		@DisplayName("일광절약 공백(존재하지 않는 현지 시각)·중복(모호한 시각)은 모집 중 아님, 같은 시간대의 일반 시각은 모집 중")
		void daylightSavingGapAndOverlap() {
			JobPosting ny = posting(1L, 2, "America/New_York");
			// 2027-03-14 02:30은 뉴욕에 없는 시각, 2027-11-07 01:30은 두 번 존재하는 시각. 둘 다 NOW 이후다.
			stub(List.of(ny), List.of(schedule(11L, ny, LocalDateTime.parse("2027-03-14T02:30")),
				schedule(12L, ny, LocalDateTime.parse("2027-11-07T01:30")),
				schedule(13L, ny, LocalDateTime.parse("2027-11-07T03:30"))));

			var rows = only(service.findMine(EMPLOYER_ID)).schedules();

			assertThat(rows).extracting(MyJobPostingsResponse.Schedule::recruiting).containsExactly(false, false, true);
		}

		@Test
		@DisplayName("공고 모집 중 = 날짜 중 하나라도 모집 중, 요약 모집 중 공고 수는 공고 단위")
		void postingAndSummary() {
			JobPosting mixed = posting(1L, 2, "Asia/Seoul");
			JobPosting ended = posting(2L, 2, "Asia/Seoul");
			JobPosting empty = posting(3L, 2, "Asia/Seoul");
			WorkSchedule past = schedule(11L, mixed, LocalDateTime.parse("2026-12-01T09:00"));
			WorkSchedule future1 = schedule(12L, mixed, LocalDateTime.parse("2026-12-20T09:00"));
			WorkSchedule future2 = schedule(13L, mixed, LocalDateTime.parse("2026-12-21T09:00"));
			WorkSchedule old = schedule(21L, ended, LocalDateTime.parse("2026-12-01T09:00"));
			stub(List.of(empty, ended, mixed), List.of(past, old, future1, future2));

			var response = service.findMine(EMPLOYER_ID);

			assertThat(posting(response, 1L).recruiting()).isTrue();
			assertThat(posting(response, 2L).recruiting()).isFalse();
			assertThat(posting(response, 3L).recruiting()).isFalse();
			assertThat(response.summary().postingCount()).isEqualTo(3);
			assertThat(response.summary().recruitingPostingCount()).isEqualTo(1);
		}
	}

	@Nested
	@DisplayName("지원자·지원 대기 집계")
	class Counting {
		@Test
		@DisplayName("공고·고용주 인원은 각 범위의 DISTINCT 결과를 그대로 사용(하위 합 아님)")
		void parentCountsAreNotSumsOfChildren() {
			JobPosting a = posting(1L, 5, "Asia/Seoul");
			JobPosting b = posting(2L, 5, "Asia/Seoul");
			stub(List.of(b, a), List.of(schedule(11L, a, LocalDateTime.parse("2026-12-20T09:00")),
				schedule(12L, a, LocalDateTime.parse("2026-12-21T09:00")), schedule(21L, b, LocalDateTime.parse("2026-12-20T09:00"))));
			// 같은 사람이 a의 두 날짜에 지원: 날짜 합 2+1=3, 공고 a는 2명. b에도 같은 사람 → 고용주 전체 2명.
			given(schedules.countOwnedSchedules(EMPLOYER_ID)).willReturn(List.of(new Counts(11L, 2L, 0L), new Counts(12L, 1L, 0L),
				new Counts(21L, 1L, 0L)));
			given(schedules.countOwnedScheduleApplicants(EMPLOYER_ID)).willReturn(List.of(new ScheduleApplicants(11L, 2L, 2L),
				new ScheduleApplicants(12L, 1L, 1L), new ScheduleApplicants(21L, 1L, 1L)));
			given(schedules.countOwnedPostingApplicants(EMPLOYER_ID)).willReturn(List.of(new PostingApplicants(1L, 2L, 2L),
				new PostingApplicants(2L, 1L, 1L)));
			given(schedules.countOwnedApplicants(EMPLOYER_ID)).willReturn(new Totals(2L, 2L));

			var response = service.findMine(EMPLOYER_ID);

			assertThat(posting(response, 1L).schedules()).extracting(MyJobPostingsResponse.Schedule::applicantCount).containsExactly(2L, 1L);
			assertThat(posting(response, 1L).schedules()).extracting(MyJobPostingsResponse.Schedule::pendingCount).containsExactly(2L, 1L);
			assertThat(posting(response, 1L).applicantCount()).isEqualTo(2L);
			assertThat(posting(response, 1L).pendingCount()).isEqualTo(2L);
			assertThat(posting(response, 2L).applicantCount()).isEqualTo(1L);
			assertThat(response.summary().applicantCount()).isEqualTo(2L);
			assertThat(response.summary().pendingCount()).isEqualTo(2L);
		}

		@Test
		@DisplayName("지원 대기는 저장소 대기 결과를 사용하며 지원자 − 확정으로 계산하지 않음")
		void pendingIsNotApplicantsMinusConfirmed() {
			JobPosting posting = posting(1L, 5, "Asia/Seoul");
			stub(List.of(posting), List.of(schedule(11L, posting, LocalDateTime.parse("2026-12-20T09:00"))));
			// 지원 5·확정 1이지만 미선정·취소가 있어 대기는 2
			given(schedules.countOwnedSchedules(EMPLOYER_ID)).willReturn(List.of(new Counts(11L, 5L, 1L)));
			given(schedules.countOwnedScheduleApplicants(EMPLOYER_ID)).willReturn(List.of(new ScheduleApplicants(11L, 5L, 2L)));
			given(schedules.countOwnedPostingApplicants(EMPLOYER_ID)).willReturn(List.of(new PostingApplicants(1L, 5L, 2L)));
			given(schedules.countOwnedApplicants(EMPLOYER_ID)).willReturn(new Totals(5L, 2L));

			var response = service.findMine(EMPLOYER_ID);
			var row = only(response).schedules().getFirst();

			assertThat(row.pendingCount()).isEqualTo(2L);
			assertThat(only(response).pendingCount()).isEqualTo(2L);
			assertThat(response.summary().pendingCount()).isEqualTo(2L);
			assertThat(row.confirmedCount()).isEqualTo(1L);
			assertThat(row.remainingSlots()).isEqualTo(4L);
		}

		@Test
		@DisplayName("집계 누락(행 없음·총계 null)은 0으로 응답")
		void missingAggregatesAreZero() {
			JobPosting posting = posting(1L, 2, "Asia/Seoul");
			stub(List.of(posting), List.of(schedule(11L, posting, LocalDateTime.parse("2026-12-20T09:00"))));
			given(schedules.countOwnedApplicants(EMPLOYER_ID)).willReturn(null);

			var response = service.findMine(EMPLOYER_ID);

			assertThat(only(response).applicantCount()).isZero();
			assertThat(only(response).pendingCount()).isZero();
			assertThat(only(response).schedules().getFirst().pendingCount()).isZero();
			assertThat(response.summary().applicantCount()).isZero();
			assertThat(response.summary().pendingCount()).isZero();
		}
	}

	@Nested
	@DisplayName("조회 범위·기준 시각·호환")
	class ScopeAndClock {
		@Test
		@DisplayName("빈 목록: 요약 0, asOf는 서버 시각(UTC 오프셋), 일정·집계 조회 없음")
		void emptyList() {
			given(postings.findByEmployer_IdOrderByIdDesc(EMPLOYER_ID)).willReturn(List.of());

			var response = service.findMine(EMPLOYER_ID);

			assertThat(response.jobPostings()).isEmpty();
			assertThat(response.summary()).isEqualTo(new MyJobPostingsResponse.Summary(0, 0, 0, 0));
			assertThat(response.asOf()).isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
			verifyNoInteractions(schedules);
		}

		@Test
		@DisplayName("한 조회에서 Clock을 한 번만 읽고 그 시각으로 asOf와 모든 모집 여부를 판정")
		void singleInstantPerQuery() {
			JobPosting posting = posting(1L, 2, "UTC");
			// 첫 시각(00:00Z) 기준으로는 미래, 두 번째로 읽힐 시각(01:00Z) 기준으로는 과거인 일정
			stub(List.of(posting), List.of(schedule(11L, posting, LocalDateTime.parse("2026-12-10T00:30")),
				schedule(12L, posting, LocalDateTime.parse("2026-12-10T00:40"))));

			var response = service.findMine(EMPLOYER_ID);

			assertThat(clock.calls).isEqualTo(1);
			assertThat(response.asOf()).isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
			assertThat(only(response).schedules()).extracting(MyJobPostingsResponse.Schedule::recruiting).containsOnly(true);
		}

		@Test
		@DisplayName("모든 저장소 조회는 세션 회원 ID로만 실행, 조회 외 호출 없음")
		void ownerScopedQueries() {
			JobPosting posting = posting(1L, 2, "Asia/Seoul");
			stub(List.of(posting), List.of(schedule(11L, posting, LocalDateTime.parse("2026-12-20T09:00"))));

			service.findMine(EMPLOYER_ID);

			verify(members).findById(EMPLOYER_ID);
			verify(postings).findByEmployer_IdOrderByIdDesc(EMPLOYER_ID);
			verify(schedules).findOwnedSchedules(EMPLOYER_ID);
			verify(schedules).countOwnedSchedules(EMPLOYER_ID);
			verify(schedules).countOwnedScheduleApplicants(EMPLOYER_ID);
			verify(schedules).countOwnedPostingApplicants(EMPLOYER_ID);
			verify(schedules).countOwnedApplicants(EMPLOYER_ID);
			verifyNoMoreInteractions(members, postings, schedules);
		}

		@Test
		@DisplayName("현재 역할이 근로자면 거절하고 공고·집계·시각을 조회하지 않음")
		void workerRejectedBeforeAnyQuery() {
			ReflectionTestUtils.setField(employer, "role", MemberRole.WORKER.name());

			assertThatThrownBy(() -> service.findMine(EMPLOYER_ID)).isInstanceOf(AccessDeniedException.class);
			verifyNoInteractions(postings, schedules);
			assertThat(clock.calls).isZero();
		}

		@Test
		@DisplayName("작목·작업 유형 이름은 코드 목록에서 변환하고 코드도 유지, 없는 코드는 null")
		void codeNames() {
			JobPosting posting = posting(1L, 2, "Asia/Seoul");
			given(codes.cropName("CROP-1")).willReturn("사과");
			given(codes.workTypeName("WORK-1")).willReturn(null);
			stub(List.of(posting), List.of());

			var p = only(service.findMine(EMPLOYER_ID));

			assertThat(p.cropCode()).isEqualTo("CROP-1");
			assertThat(p.cropName()).isEqualTo("사과");
			assertThat(p.workTypeCode()).isEqualTo("WORK-1");
			assertThat(p.workTypeName()).isNull();
		}

		@Test
		@DisplayName("기존 3인자 생성자도 동작(기본 코드 목록·시스템 시각), 기존 필드·남은 정원 정책 유지")
		void legacyConstructorCompatible() {
			var legacy = new JobPostingQueryService(members, postings, schedules);
			JobPosting posting = posting(1L, 3, "Asia/Seoul");
			stub(List.of(posting), List.of(schedule(11L, posting, LocalDateTime.parse("2099-12-20T09:00"))));
			given(schedules.countOwnedSchedules(EMPLOYER_ID)).willReturn(List.of(new Counts(11L, 4L, 1L)));

			var response = legacy.findMine(EMPLOYER_ID);
			var row = only(response).schedules().getFirst();

			assertThat(row.applicantCount()).isEqualTo(4L);
			assertThat(row.confirmedCount()).isEqualTo(1L);
			assertThat(row.remainingSlots()).isEqualTo(2L);
			assertThat(row.recruiting()).isTrue();
			assertThat(response.asOf()).isNotNull();
			assertThat(only(response).cropName()).isNull();
		}

		@Test
		@DisplayName("기존 1인자 응답 생성자는 요약을 공고 수와 0으로 채움(기존 테스트 소비 코드 호환)")
		void legacyResponseConstructor() {
			var response = new MyJobPostingsResponse(List.of());

			assertThat(response.summary()).isEqualTo(new MyJobPostingsResponse.Summary(0, 0, 0, 0));
			assertThat(response.asOf()).isNull();
		}
	}

	// ---- fixtures ----

	private static final class CountingClock extends Clock {
		private final Instant base;
		int calls;
		CountingClock(Instant base) { this.base = base; }
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId zone) { return this; }
		// 두 번째 이후 호출은 1시간씩 늦은 시각을 돌려준다. 한 번만 읽는다면 결과에 드러나지 않는다.
		@Override public Instant instant() { return base.plusSeconds(3600L * calls++); }
	}

	record Counts(Long getWorkScheduleId, long getApplicantCount, long getConfirmedCount)
		implements WorkScheduleRepository.ScheduleCounts {}

	record ScheduleApplicants(Long getWorkScheduleId, long getApplicantCount, long getPendingCount)
		implements WorkScheduleRepository.ScheduleApplicantCounts {}

	record PostingApplicants(Long getJobPostingId, long getApplicantCount, long getPendingCount)
		implements WorkScheduleRepository.PostingApplicantCounts {}

	record Totals(long getApplicantCount, long getPendingCount) implements WorkScheduleRepository.ApplicantCounts {}

	private Member member(long id, MemberRole role) {
		Member member = new Member("employer-" + id, "hash", "고용주", role);
		ReflectionTestUtils.setField(member, "id", id);
		given(members.findById(id)).willReturn(Optional.of(member));
		return member;
	}

	private JobPosting posting(long id, int headcount, String timeZone) {
		var request = new CreateJobPostingRequest("공고 " + id, "설명 " + id, "CROP-" + id, "WORK-" + id, "작업지 " + id,
			new BigDecimal("37.123456"), new BigDecimal("127.123456"), "GMT+9", headcount, 100000L + id * 1000, List.of(),
			"OPEN_FIELD_HARVEST");
		JobPosting posting = new JobPosting(employer, request);
		ReflectionTestUtils.setField(posting, "id", id);
		ReflectionTestUtils.setField(posting, "timeZone", timeZone);
		return posting;
	}

	private static WorkSchedule schedule(long id, JobPosting posting, LocalDateTime start) {
		LocalDate date = start.toLocalDate();
		var request = new CreateJobPostingRequest.Schedule(date, start, start.plusHours(8), null, null);
		WorkSchedule schedule = new WorkSchedule(posting, request);
		ReflectionTestUtils.setField(schedule, "id", id);
		return schedule;
	}

	private void stub(List<JobPosting> owned, List<WorkSchedule> ownedSchedules) {
		given(postings.findByEmployer_IdOrderByIdDesc(EMPLOYER_ID)).willReturn(owned);
		given(schedules.findOwnedSchedules(EMPLOYER_ID)).willReturn(ownedSchedules);
	}

	private static MyJobPostingsResponse.Posting only(MyJobPostingsResponse response) {
		assertThat(response.jobPostings()).hasSize(1);
		return response.jobPostings().getFirst();
	}

	private static MyJobPostingsResponse.Posting posting(MyJobPostingsResponse response, long id) {
		return response.jobPostings().stream().filter(p -> p.jobPostingId() == id).findFirst().orElseThrow();
	}
}
