package com.wonday.farm.job.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.wonday.farm.application.repository.MyApplicationQueryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

// 검증자 추가(2026-12-01 farm-employer-jobs): 고용주 지원자·지원 대기 집계 native SQL의 문자열 선언 확인이다.
// 실제 MySQL에서 JOIN 중복·DISTINCT·표시 상태·is_current 결과가 맞는지는 실행하지 않았다(통합 검증 대상).
@DisplayName("고용주 지원자·지원 대기 집계 SQL 선언 (문자열 검사)")
class EmployerJobAggregationQueryDeclarationTest {
	private static String sql(String name) throws Exception {
		return WorkScheduleRepository.class.getMethod(name, long.class).getAnnotation(Query.class).value().replaceAll("\\s+", " ");
	}
	private static String norm(String value) { return value.replaceAll("\\s+", " "); }

	@Test
	@DisplayName("세 집계 모두 소유자 조건(posting.employer_id = :employerId)과 native 쿼리")
	void ownerCondition() throws Exception {
		for (String name : new String[] {"countOwnedScheduleApplicants", "countOwnedPostingApplicants", "countOwnedApplicants"}) {
			var query = WorkScheduleRepository.class.getMethod(name, long.class).getAnnotation(Query.class);
			assertThat(query.nativeQuery()).as(name).isTrue();
			assertThat(sql(name)).as(name).contains("where posting.employer_id = :employerId")
				.doesNotContain("worker_id = :", "phone", "identity", "password", "login_id");
		}
	}

	@Test
	@DisplayName("지원자는 모든 회차·상태의 count(distinct app.worker_id): is_current로 거르지 않음")
	void applicantDistinctAllRounds() throws Exception {
		String counts = norm(WorkScheduleRepository.OWNER_APPLICANT_COUNTS);
		assertThat(counts).startsWith("count(distinct app.worker_id) as applicantCount")
			.doesNotContain("count(distinct app.id)", "count(*)");
		// is_current는 대기 집계의 case 안에서만 사용한다.
		assertThat(counts.indexOf("is_current")).isGreaterThan(counts.indexOf("as applicantCount"));
	}

	@Test
	@DisplayName("지원 대기는 현재 회차 + 공통 표시 상태 PENDING인 근로자의 count(distinct ...)")
	void pendingCurrentDisplayStatus() throws Exception {
		assertThat(norm(WorkScheduleRepository.OWNER_APPLICANT_COUNTS)).contains(norm(
			"count(distinct case when app.is_current = 1 and (" + MyApplicationQueryRepository.DISPLAY_STATUS
				+ ") = 'PENDING' then app.worker_id end) as pendingCount"));
	}

	@Test
	@DisplayName("공통 표시 상태: 근무 생성(확정·취소·조기 종료·완료)과 REMOVED 날짜가 PENDING보다 먼저 판정")
	void displayStatusPrecedence() {
		String status = norm(MyApplicationQueryRepository.DISPLAY_STATUS);
		int cancelled = status.indexOf("change_record.change_type = 'CANCELLED' then 'CANCELLED'");
		int early = status.indexOf("change_record.change_type = 'EARLY_ENDED' then 'EARLY_ENDED'");
		int completed = status.indexOf("assignment.completed_at_utc is not null then 'COMPLETED'");
		int confirmed = status.indexOf("when assignment.id is not null then 'CONFIRMED'");
		int removed = status.indexOf("when schedule.status = 'REMOVED' then 'CANCELLED'");
		int pending = status.indexOf("when app.status = 'PENDING' then 'PENDING'");
		assertThat(new int[] {cancelled, early, completed, confirmed, removed, pending}).doesNotContain(-1);
		assertThat(pending).isGreaterThan(cancelled).isGreaterThan(early).isGreaterThan(completed)
			.isGreaterThan(confirmed).isGreaterThan(removed);
		// PAUSED·CLOSED 날짜는 REMOVED처럼 취소로 바꾸지 않는다(PAUSED의 현재 대기는 포함).
		assertThat(status).doesNotContain("'PAUSED'", "'CLOSED'");
		// SELECTED 표식만 있는 지원은 PENDING이 아니다.
		assertThat(status).doesNotContain("app.status = 'SELECTED' then 'PENDING'");
	}

	@Test
	@DisplayName("FROM은 표시 상태가 쓰는 별칭(app·schedule·assignment·change_record)을 모두 LEFT JOIN")
	void fromJoinsDisplayStatusAliases() {
		String from = norm(WorkScheduleRepository.OWNER_APPLICANT_FROM);
		assertThat(from).startsWith("from job_posting posting")
			.contains("left join work_schedule schedule on schedule.job_posting_id = posting.id",
				"left join application app on app.work_schedule_id = schedule.id",
				"left join work_assignment assignment on assignment.application_id = app.id",
				"left join work_change change_record on change_record.assignment_id = assignment.id");
	}

	@Test
	@DisplayName("범위별 그룹: 날짜는 schedule.id(일정 없는 행 제외), 공고는 posting.id, 고용주 전체는 그룹 없음")
	void groupingPerScope() throws Exception {
		assertThat(sql("countOwnedScheduleApplicants")).startsWith("select schedule.id as workScheduleId,")
			.contains("and schedule.id is not null").endsWith("group by schedule.id");
		assertThat(sql("countOwnedPostingApplicants")).startsWith("select posting.id as jobPostingId,").endsWith("group by posting.id");
		assertThat(sql("countOwnedApplicants")).startsWith("select count(distinct app.worker_id) as applicantCount")
			.doesNotContain("group by");
	}

	@Test
	@DisplayName("기존 날짜별 지원자·확정 인원 쿼리는 그대로(지원자 DISTINCT, 확정은 CANCELLED 제외)")
	void existingScheduleCountsUnchanged() throws Exception {
		assertThat(sql("countOwnedSchedules")).contains("count(distinct application.worker_id) as applicantCount",
			"count(distinct case when change_record.id is null or change_record.change_type <> 'CANCELLED' then assignment.id end) as confirmedCount",
			"where posting.employer_id = :employerId");
	}
}
