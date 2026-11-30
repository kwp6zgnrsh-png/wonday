package com.wonday.farm.demo.recruitmentclose;

import static com.wonday.farm.work.testsupport.RecruitmentCloseWorld.KEY;
import static com.wonday.farm.work.testsupport.RecruitmentCloseWorld.KEY2;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.RecruitmentClosure;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import com.wonday.farm.work.testsupport.RecruitmentCloseWorld;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

// 저장소 mock. 실제 JPQL 필터(고용주·공고·일정)·정렬의 DB 결과는 검증하지 않는다.
@DisplayName("WORK-05 farm-demo 저장 이력 조회")
class DemoRecruitmentCloseQueryServiceTest {
	private RecruitmentCloseWorld w;
	private DemoRecruitmentCloseRepository history;
	private DemoRecruitmentCloseQueryService service;
	private final List<RecruitmentClosure> rows = new ArrayList<>();

	@BeforeEach
	void setUp() {
		w = new RecruitmentCloseWorld().normal();
		history = mock(DemoRecruitmentCloseRepository.class);
		given(history.findHistory(anyLong(), anyLong(), anyLong())).willAnswer(i -> rows.stream()
			.filter(r -> r.getEmployerId() == i.<Long>getArgument(0).longValue() && r.getJobPostingId() == i.<Long>getArgument(1).longValue()
				&& r.getWorkScheduleId() == i.<Long>getArgument(2).longValue()).toList());
		service = new DemoRecruitmentCloseQueryService(w.members, w.targets, history);
	}
	private RecruitmentClosure row(long id, long employer, long posting, long schedule, WorkSchedule.Status prev, String at, long confirmed, long notSelected) {
		var c = new RecruitmentClosure(employer, posting, schedule, prev, LocalDateTime.parse(at), confirmed, notSelected);
		ReflectionTestUtils.setField(c, "id", id);
		rows.add(c);
		return c;
	}
	private static void fails(Runnable call, HttpStatus status, String code) {
		assertThatThrownBy(call::run).isInstanceOfSatisfying(RecruitmentCloseException.class, e -> {
			assertThat(e.status()).isEqualTo(status);
			assertThat(e.code()).isEqualTo(code);
		});
	}

	@Test
	@DisplayName("마감 전: 이력 0건·현재 마감 ID null·지원 목록(사유·연결 null·확정 근무 ID·상태)")
	void beforeClose() {
		var r = service.find(w.employer, w.postingId, w.scheduleId);
		assertThat(r.jobPostingId()).isEqualTo(w.postingId);
		assertThat(r.workScheduleId()).isEqualTo(w.scheduleId);
		assertThat(r.recruitmentStatus()).isEqualTo(WorkSchedule.Status.OPEN);
		assertThat(r.currentClosureId()).isNull();
		assertThat(r.items()).isEmpty();
		assertThat(r.applications()).extracting(DemoRecruitmentCloseQueryService.ApplicationItem::applicationId)
			.containsExactly(8001L, 8002L, 8003L, 8004L, 8005L);
		var cancelled = r.applications().get(2);
		assertThat(cancelled.assignmentId()).isEqualTo(7003L);
		assertThat(cancelled.workStatus()).isEqualTo("CANCELLED");
		assertThat(r.applications().get(4).notSelectedReasonCode()).isEqualTo("WORK_CANCELLED");
		assertThat(r.applications().get(4).closureId()).isNull();
		assertThat(r.applications().get(0).applicationRound()).isEqualTo(2);
	}

	@Test
	@DisplayName("실제 마감 후: 저장 이력·현재 연결·미선정 사유 RECRUITMENT_CLOSED·마감 ID·기존 확정 근무 ID·상태, +09:00 시각")
	void afterRealClose() {
		var closed = w.service.close(w.employer, w.postingId, w.scheduleId, KEY, w.latest());
		rows.addAll(w.storedClosures);
		var r = service.find(w.employer, w.postingId, w.scheduleId);
		assertThat(r.recruitmentStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
		assertThat(r.currentClosureId()).isEqualTo(closed.closureId());
		assertThat(r.items()).hasSize(1);
		var item = r.items().get(0);
		assertThat(item.closureId()).isEqualTo(901L);
		assertThat(item.employerId()).isEqualTo(w.employer);
		assertThat(item.previousStatus()).isEqualTo(WorkSchedule.Status.OPEN);
		assertThat(item.closedAt()).isEqualTo(closed.closedAt()).isEqualTo(OffsetDateTime.parse("2026-12-05T12:04:05.123456+09:00"));
		assertThat(item.confirmedCount()).isEqualTo(2);
		assertThat(item.notSelectedCount()).isEqualTo(1);
		var pending = r.applications().get(3);
		assertThat(pending.applicationStatus()).isEqualTo("NOT_SELECTED");
		assertThat(pending.notSelectedReasonCode()).isEqualTo("RECRUITMENT_CLOSED");
		assertThat(pending.closureId()).isEqualTo(901L);
		assertThat(pending.workStatus()).isEqualTo("NOT_SELECTED");
		assertThat(r.applications().get(0).assignmentId()).isEqualTo(7001L);
		assertThat(r.applications().get(0).workStatus()).isEqualTo("CONFIRMED");

		// 동일 재요청·이미 CLOSED 새 요청 후에도 이력 1건·최초 시각 유지
		w.clock.now = Instant.parse("2026-12-06T00:00:00Z");
		w.service.close(w.employer, w.postingId, w.scheduleId, KEY2, w.latest());
		rows.clear(); rows.addAll(w.storedClosures);
		var again = service.find(w.employer, w.postingId, w.scheduleId);
		assertThat(again.items()).hasSize(1);
		assertThat(again.items().get(0)).isEqualTo(item);
	}

	@Test
	@DisplayName("다른 고용주·다른 공고·다른 일정의 이력은 섞이지 않음, 여러 이력은 저장소 순서대로 매핑")
	void isolation() {
		row(901, w.employer, w.postingId, w.scheduleId, WorkSchedule.Status.OPEN, "2026-12-01T00:00:00.000001", 2, 1);
		row(902, 77, w.postingId, w.scheduleId, WorkSchedule.Status.OPEN, "2026-12-01T00:00:00", 9, 9);
		row(903, w.employer, 102, w.scheduleId, WorkSchedule.Status.OPEN, "2026-12-01T00:00:00", 9, 9);
		row(904, w.employer, w.postingId, 202, WorkSchedule.Status.OPEN, "2026-12-01T00:00:00", 9, 9);
		row(905, w.employer, w.postingId, w.scheduleId, WorkSchedule.Status.PAUSED, "2026-12-03T00:00:00", 2, 0);
		var r = service.find(w.employer, w.postingId, w.scheduleId);
		assertThat(r.items()).extracting(DemoRecruitmentCloseQueryService.HistoryItem::closureId).containsExactly(901L, 905L);
		assertThat(r.items().get(1).previousStatus()).isEqualTo(WorkSchedule.Status.PAUSED);
		assertThat(r.items().get(0).closedAt()).isEqualTo(OffsetDateTime.parse("2026-12-01T09:00:00.000001+09:00"));
		verify(history).findHistory(w.employer, w.postingId, w.scheduleId);
	}

	@Test
	@DisplayName("CLOSED이지만 일반 마감 연결 없음·OPEN 상태: currentClosureId null")
	void noCurrentLink() {
		w.status(WorkSchedule.Status.CLOSED);
		assertThat(service.find(w.employer, w.postingId, w.scheduleId).currentClosureId()).isNull();
		row(901, w.employer, w.postingId, w.scheduleId, WorkSchedule.Status.OPEN, "2026-12-01T00:00:00", 2, 1);
		w.status(WorkSchedule.Status.OPEN);
		ReflectionTestUtils.setField(w.schedule, "recruitmentClosureId", 901L);
		var r = service.find(w.employer, w.postingId, w.scheduleId);
		assertThat(r.currentClosureId()).isNull();
		assertThat(r.items()).hasSize(1);
	}

	@Test
	@DisplayName("잘못된 이력(다른 고용주·다른 일정 행·ID 없음·시각 없음·음수)·현재 연결 불일치는 503")
	void invalidRows() {
		var bad = new RecruitmentClosure(w.employer, w.postingId, w.scheduleId, WorkSchedule.Status.OPEN, LocalDateTime.parse("2026-12-01T00:00:00"), 0, 0);
		willReturn(List.of(bad)).given(history).findHistory(w.employer, w.postingId, w.scheduleId);
		fails(() -> service.find(w.employer, w.postingId, w.scheduleId), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
		ReflectionTestUtils.setField(bad, "id", 901L);
		ReflectionTestUtils.setField(bad, "closedAtUtc", null);
		fails(() -> service.find(w.employer, w.postingId, w.scheduleId), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
		ReflectionTestUtils.setField(bad, "closedAtUtc", LocalDateTime.parse("2026-12-01T00:00:00"));
		ReflectionTestUtils.setField(bad, "employerId", 77L);
		fails(() -> service.find(w.employer, w.postingId, w.scheduleId), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
		ReflectionTestUtils.setField(bad, "employerId", w.employer);
		ReflectionTestUtils.setField(bad, "workScheduleId", 202L);
		fails(() -> service.find(w.employer, w.postingId, w.scheduleId), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
		ReflectionTestUtils.setField(bad, "workScheduleId", w.scheduleId);
		ReflectionTestUtils.setField(bad, "jobPostingId", 102L);
		fails(() -> service.find(w.employer, w.postingId, w.scheduleId), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
		ReflectionTestUtils.setField(bad, "jobPostingId", w.postingId);
		ReflectionTestUtils.setField(bad, "notSelectedCount", -1L);
		fails(() -> service.find(w.employer, w.postingId, w.scheduleId), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
		ReflectionTestUtils.setField(bad, "notSelectedCount", 0L);
		assertThat(service.find(w.employer, w.postingId, w.scheduleId).items()).hasSize(1);
		// 현재 연결 ID가 저장 이력에 없음
		w.status(WorkSchedule.Status.CLOSED);
		ReflectionTestUtils.setField(w.schedule, "recruitmentClosureId", 999L);
		fails(() -> service.find(w.employer, w.postingId, w.scheduleId), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
	}

	@Test
	@DisplayName("권한·소유권: 근로자·회원 없음 AccessDenied, 소유 일정 없음 404, ID 0 이하 400 — 이력 조회 전 중단")
	void guards() {
		fails(() -> service.find(w.employer, 102, w.scheduleId), HttpStatus.NOT_FOUND, "WORK_SCHEDULE_NOT_FOUND");
		fails(() -> service.find(0, w.postingId, w.scheduleId), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
		fails(() -> service.find(w.employer, w.postingId, -1), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
		assertThatThrownBy(() -> service.find(77, w.postingId, w.scheduleId)).isInstanceOf(AccessDeniedException.class);
		willReturn(Optional.of(SelectionFixtures.member(w.employer, MemberRole.WORKER))).given(w.members).findById(w.employer);
		assertThatThrownBy(() -> service.find(w.employer, w.postingId, w.scheduleId)).isInstanceOf(AccessDeniedException.class);
		verifyNoInteractions(history);
	}

	@Test
	@DisplayName("모순 명단은 정상으로 추측하지 않음(409)")
	void contradiction() {
		ReflectionTestUtils.setField(w.find(8004), "status", "SELECTED");
		fails(() -> service.find(w.employer, w.postingId, w.scheduleId), HttpStatus.CONFLICT, "WORK_STATE_CONFLICT");
	}

	@Test
	@DisplayName("조회는 저장·변경·잠금을 하지 않음: 지원·일정 상태 그대로, 잠금 조회·저장 호출 없음")
	void readOnly() {
		row(901, w.employer, w.postingId, w.scheduleId, WorkSchedule.Status.OPEN, "2026-12-01T00:00:00", 2, 1);
		service.find(w.employer, w.postingId, w.scheduleId);
		assertThat(w.find(8004).getStatus()).isEqualTo("PENDING");
		assertThat(w.schedule.getStatus()).isEqualTo(WorkSchedule.Status.OPEN);
		verify(w.targets, never()).findCurrentForUpdate(anyLong());
		verify(w.targets, never()).findAssignmentsForUpdate(any());
		verify(w.targets, never()).findChangesForUpdate(any());
		verifyNoInteractions(w.closures, w.receipts, w.requestLocks, w.postings, w.schedules);
		assertThat(DemoRecruitmentCloseRepository.class.getDeclaredMethods()).extracting(m -> m.getName()).containsExactly("findHistory");
		assertThat(w.clock.reads).isZero();
	}

	@Test
	@DisplayName("큰 ID(Long 캐시 범위 밖): 고용주·공고·일정 비교와 현재 연결 매칭 정상")
	void largeIds() {
		var big = new RecruitmentCloseWorld(700_001L, 700_101L, 700_201L);
		big.app(900_002, 800_002, 1, "PENDING", true);
		big.service.close(big.employer, big.postingId, big.scheduleId, KEY, big.latest());
		var bigRows = new ArrayList<>(big.storedClosures);
		ReflectionTestUtils.setField(bigRows.get(0), "id", 9_000_001L);
		ReflectionTestUtils.setField(big.schedule, "recruitmentClosureId", 9_000_001L);
		var repo = mock(DemoRecruitmentCloseRepository.class);
		given(repo.findHistory(700_001L, 700_101L, 700_201L)).willReturn(bigRows);
		var r = new DemoRecruitmentCloseQueryService(big.members, big.targets, repo).find(700_001L, 700_101L, 700_201L);
		assertThat(r.currentClosureId()).isEqualTo(9_000_001L);
		assertThat(r.items()).hasSize(1);
	}
}
