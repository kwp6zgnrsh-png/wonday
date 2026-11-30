package com.wonday.farm.work.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import com.wonday.farm.work.testsupport.RecruitmentCloseWorld;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("WORK-05 명단 확인값·집계 RecruitmentCloseTargets")
class RecruitmentCloseTargetsTest {
	private RecruitmentCloseWorld w;

	@BeforeEach
	void setUp() { w = new RecruitmentCloseWorld().normal(); }

	private List<com.wonday.farm.application.entity.JobApplication> currentApps() {
		return w.apps.stream().filter(a -> a.isCurrent()).toList();
	}
	private RecruitmentCloseTargets.Snapshot snap() {
		return RecruitmentCloseTargets.snapshot(w.employer, w.schedule, currentApps(), w.assignments.stream()
			.filter(a -> currentApps().stream().anyMatch(app -> app.getId().equals(a.getApplicationId()))).toList(), w.existing);
	}
	private String changedBy(Consumer<RecruitmentCloseWorld> change) {
		String before = snap().version();
		change.accept(w);
		String after = snap().version();
		assertThat(after).matches("[0-9a-f]{64}");
		return before.equals(after) ? "SAME" : "CHANGED";
	}
	private static void unavailable(Runnable call) {
		assertThatThrownBy(call::run).isInstanceOfSatisfying(RecruitmentCloseException.class,
			e -> assertThat(e.code()).isEqualTo("SERVICE_UNAVAILABLE"));
	}
	private static void conflict(Runnable call) {
		assertThatThrownBy(call::run).isInstanceOfSatisfying(RecruitmentCloseException.class, e -> {
			assertThat(e.status()).isEqualTo(HttpStatus.CONFLICT);
			assertThat(e.code()).isEqualTo("WORK_STATE_CONFLICT");
		});
	}

	@Test
	@DisplayName("집계: 확정은 CANCELLED 제외·실제 근무 기준, 대기는 현재 PENDING, 항목은 지원 ID 오름차순")
	void counts() {
		var s = snap();
		assertThat(s.confirmedCount()).isEqualTo(2);
		assertThat(s.pendingCount()).isEqualTo(1);
		assertThat(s.entries()).extracting(e -> e.application().getId()).containsExactly(8001L, 8002L, 8003L, 8004L, 8005L);
		assertThat(s.entries()).extracting(RecruitmentCloseTargets.Entry::workStatus)
			.containsExactly("CONFIRMED", "CONFIRMED", "CANCELLED", "PENDING", "NOT_SELECTED");
		var view = s.entries().get(2).view();
		assertThat(view.assignmentId()).isEqualTo(7003L);
		assertThat(view.applicationStatus()).isEqualTo("SELECTED");
		assertThat(s.entries().get(3).view().assignmentId()).isNull();
	}

	@Test
	@DisplayName("집계: 조기 종료·완료는 확정 인원에 포함")
	void earlyEndAndCompletedCounted() {
		w.change(9001, 7001, WorkChange.Type.EARLY_ENDED, 1, "조기 종료");
		w.assignments.get(1).complete(LocalDateTime.parse("2026-12-10T08:00:00"), w.employer);
		var s = snap();
		assertThat(s.confirmedCount()).isEqualTo(2);
		assertThat(s.entries()).extracting(RecruitmentCloseTargets.Entry::workStatus).startsWith("EARLY_ENDED", "COMPLETED", "CANCELLED");
	}

	@Test
	@DisplayName("빈 명단: 확인값 생성, 확정·대기 0")
	void empty() {
		var s = RecruitmentCloseTargets.snapshot(w.employer, w.schedule, List.of(), List.of(), List.of());
		assertThat(s.version()).matches("[0-9a-f]{64}");
		assertThat(s.confirmedCount()).isZero();
		assertThat(s.pendingCount()).isZero();
		assertThat(s.entries()).isEmpty();
	}

	@Test
	@DisplayName("조회 순서가 달라도 같은 대상이면 같은 확인값")
	void orderIndependent() {
		var base = snap().version();
		var apps = new ArrayList<>(currentApps()); Collections.reverse(apps);
		var assigned = new ArrayList<>(w.assignments.stream().filter(a -> a.getApplicationId() != 7990).toList()); Collections.reverse(assigned);
		var changes = new ArrayList<>(w.existing); Collections.reverse(changes);
		assertThat(RecruitmentCloseTargets.snapshot(w.employer, w.schedule, apps, assigned, changes).version()).isEqualTo(base);
	}

	@Test
	@DisplayName("변경 감지: 인원수가 같아도 구성원(근로자) 교체, 회차·지원 상태·미선정 사유 변화")
	void membership() {
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.find(8002), "workerId", 99L))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.find(8004), "applicationRound", 3))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.find(8005), "notSelectedReasonCode", null))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.find(8004), "status", "NOT_SELECTED"))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.find(8005), "recruitmentClosureId", 901L))).isEqualTo("CHANGED");
	}

	@Test
	@DisplayName("변경 감지: 대기자만 추가, 새 선정(대기→선정+근무), 같은 인원의 지원 ID 교체")
	void pendingAndSelection() {
		assertThat(changedBy(x -> x.app(8006, 16, 1, "PENDING", true))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> { ReflectionTestUtils.setField(x.find(8004), "status", "SELECTED"); x.confirm(8004, 7004); })).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.find(8006), "id", 8007L))).isEqualTo("CHANGED");
	}

	@Test
	@DisplayName("변경 감지: 개인 취소·조기 종료·완료·근무 ID 교체")
	void workState() {
		assertThat(changedBy(x -> x.change(9001, 7001, WorkChange.Type.CANCELLED, 1, "취소"))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> x.change(9002, 7002, WorkChange.Type.EARLY_ENDED, 1, "조기"))).isEqualTo("CHANGED");
		var w2 = new RecruitmentCloseWorld().normal(); w = w2;
		assertThat(changedBy(x -> x.assignments.get(0).complete(LocalDateTime.parse("2026-12-10T08:00:00"), x.employer))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.assignments.get(1), "id", 7102L))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.existing.get(0), "id", 9103L))).isEqualTo("CHANGED");
	}

	@Test
	@DisplayName("변경 감지: 일정 상태·조건 버전·시작 시각·현재 마감 연결·공고 조건(일당·위치·정원)")
	void scheduleConditions() {
		assertThat(changedBy(x -> x.status(WorkSchedule.Status.PAUSED))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.schedule, "termsVersion", 4))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.schedule, "plannedStartAt", LocalDateTime.parse("2026-12-10T10:00:00")))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.schedule, "recruitmentClosureId", 901L))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.posting, "dailyWage", 130000L))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.posting, "workLocation", "다른 작업지"))).isEqualTo("CHANGED");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.posting, "headcount", 5))).isEqualTo("CHANGED");
	}

	@Test
	@DisplayName("변경 없음: 기존 취소의 사유·설명·sourceVersion 보완, 고용주 이름 변경, 약정 아닌 근무 확정 시각")
	void notIncluded() {
		assertThat(changedBy(x -> x.existing.get(0).revise(WorkChange.Reason.WEATHER, WorkChange.WeatherReason.RAIN, "강수 보완",
			LocalDateTime.parse("2026-12-02T00:00:00")))).isEqualTo("SAME");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.existing.get(0), "sourceVersion", 7L))).isEqualTo("SAME");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.posting.getEmployer(), "name", "바뀐 이름"))).isEqualTo("SAME");
		assertThat(changedBy(x -> ReflectionTestUtils.setField(x.find(8001), "appliedAtUtc", LocalDateTime.parse("2026-11-01T00:00:00")))).isEqualTo("SAME");
	}

	@Test
	@DisplayName("모순 데이터(409): SELECTED인데 근무 없음, PENDING·NOT_SELECTED인데 근무 있음, 알 수 없는 지원 상태")
	void contradictions() {
		var a = new RecruitmentCloseWorld().normal(); w = a;
		ReflectionTestUtils.setField(w.find(8004), "status", "SELECTED");
		conflict(this::snap);
		w = new RecruitmentCloseWorld().normal();
		ReflectionTestUtils.setField(w.find(8001), "status", "PENDING");
		conflict(this::snap);
		w = new RecruitmentCloseWorld().normal();
		w.confirm(8005, 7005);
		conflict(this::snap);
		w = new RecruitmentCloseWorld().normal();
		ReflectionTestUtils.setField(w.find(8004), "status", "WITHDRAWN");
		conflict(this::snap);
	}

	@Test
	@DisplayName("해석 불가(503): 중복 지원·같은 근로자 2건·다른 일정·과거 회차·근무 2건·변경 2건·소속 없는 근무/변경·완료+변경·완료 정보 반쪽")
	void unreadable() {
		var apps = currentApps();
		var assigned = w.assignments.stream().filter(a -> a.getApplicationId() != 7990).toList();
		var dup = new ArrayList<>(apps); dup.add(apps.get(0));
		unavailable(() -> RecruitmentCloseTargets.snapshot(w.employer, w.schedule, dup, assigned, w.existing));
		var sameWorker = new RecruitmentCloseWorld().normal(); sameWorker.app(8009, 11, 1, "PENDING", true);
		unavailable(() -> RecruitmentCloseTargets.snapshot(w.employer, w.schedule, sameWorker.apps.stream().filter(x -> x.isCurrent()).toList(), assigned, w.existing));
		var other = new RecruitmentCloseWorld().normal();
		ReflectionTestUtils.setField(other.find(8004), "workScheduleId", 202L);
		unavailable(() -> RecruitmentCloseTargets.snapshot(other.employer, other.schedule, other.apps.stream().filter(x -> x.isCurrent()).toList(), assigned, other.existing));
		unavailable(() -> RecruitmentCloseTargets.snapshot(w.employer, w.schedule, w.apps, w.assignments, w.existing));
		var twice = new ArrayList<>(assigned); twice.add(w.confirm(8001, 7101));
		unavailable(() -> RecruitmentCloseTargets.snapshot(w.employer, w.schedule, apps, twice, w.existing));
		var orphan = new ArrayList<>(assigned); orphan.add(w.confirm(9999, 7999));
		unavailable(() -> RecruitmentCloseTargets.snapshot(w.employer, w.schedule, apps, orphan, w.existing));
		var twoChanges = new ArrayList<>(w.existing); twoChanges.add(w.change(9004, 7003, WorkChange.Type.CANCELLED, 3, "x"));
		unavailable(() -> RecruitmentCloseTargets.snapshot(w.employer, w.schedule, apps, assigned, twoChanges));
		var strayChange = List.of(w.change(9005, 7999, WorkChange.Type.CANCELLED, 1, "x"));
		unavailable(() -> RecruitmentCloseTargets.snapshot(w.employer, w.schedule, apps, assigned, strayChange));

		var completedChanged = new RecruitmentCloseWorld().normal(); w = completedChanged;
		w.assignments.get(2).complete(LocalDateTime.parse("2026-12-10T08:00:00"), w.employer);
		unavailable(this::snap);
		var half = new RecruitmentCloseWorld().normal(); w = half;
		ReflectionTestUtils.setField(w.assignments.get(0), "completedAtUtc", LocalDateTime.parse("2026-12-10T08:00:00"));
		unavailable(this::snap);
		var half2 = new RecruitmentCloseWorld().normal(); w = half2;
		ReflectionTestUtils.setField(w.assignments.get(0), "completedBy", 10L);
		unavailable(this::snap);
		var noType = new RecruitmentCloseWorld().normal(); w = noType;
		ReflectionTestUtils.setField(w.existing.get(0), "changeType", null);
		unavailable(this::snap);
		var noId = new RecruitmentCloseWorld().normal(); w = noId;
		ReflectionTestUtils.setField(w.find(8004), "id", null);
		unavailable(() -> RecruitmentCloseTargets.snapshot(w.employer, w.schedule, w.apps.stream().filter(x -> x.isCurrent()).toList(), List.of(), List.of()));
	}

	@Test
	@DisplayName("해석 불가(503): 일정 ID·상태·공고 ID 누락")
	void scheduleMissing() {
		ReflectionTestUtils.setField(w.schedule, "status", null);
		unavailable(() -> RecruitmentCloseTargets.snapshot(w.employer, w.schedule, List.of(), List.of(), List.of()));
		var x = new RecruitmentCloseWorld();
		ReflectionTestUtils.setField(x.schedule, "id", null);
		unavailable(() -> RecruitmentCloseTargets.snapshot(x.employer, x.schedule, List.of(), List.of(), List.of()));
		var y = new RecruitmentCloseWorld();
		ReflectionTestUtils.setField(y.posting, "id", null);
		unavailable(() -> RecruitmentCloseTargets.snapshot(y.employer, y.schedule, List.of(), List.of(), List.of()));
	}

	@Test
	@DisplayName("큰 ID(Long 캐시 범위 밖)에서도 일정 소속 비교·집계가 정상")
	void largeIds() {
		var big = new RecruitmentCloseWorld(700_001L, 700_101L, 700_201L);
		big.app(900_001, 800_001, 1, "SELECTED", true); big.confirm(900_001, 910_001);
		big.app(900_002, 800_002, 1, "PENDING", true);
		var s = RecruitmentCloseTargets.snapshot(big.employer, big.schedule, big.apps, big.assignments, List.of());
		assertThat(s.confirmedCount()).isEqualTo(1);
		assertThat(s.pendingCount()).isEqualTo(1);
	}
}
