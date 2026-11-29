package com.wonday.farm.change.service;

import static com.wonday.farm.change.testsupport.CancelAllWorld.EMPLOYER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.exception.WorkCancellationAllException;
import com.wonday.farm.change.testsupport.CancelAllWorld;
import com.wonday.farm.job.entity.WorkSchedule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;

// 순수 명단 지문 계산. 저장소를 거치지 않고 엔티티 목록을 직접 넘긴다.
@DisplayName("CHANGE-05 명단 확인값 (WorkCancellationAllTargets)")
class WorkCancellationAllTargetsTest {
	private static WorkCancellationAllTargets.Snapshot snap(CancelAllWorld w) {
		var current = w.apps.stream().filter(a -> a.isCurrent()).toList();
		var ids = current.stream().map(a -> a.getId()).toList();
		var assigned = w.assignments.stream().filter(a -> ids.contains(a.getApplicationId())).toList();
		var aIds = assigned.stream().map(a -> a.getId()).toList();
		var changes = w.existing.stream().filter(c -> aIds.contains(c.getAssignmentId())).toList();
		return WorkCancellationAllTargets.snapshot(EMPLOYER, w.schedule, current, assigned, changes);
	}
	private static String changedBy(Consumer<CancelAllWorld> mutation) {
		var w = new CancelAllWorld().normal();
		mutation.accept(w);
		return snap(w).version();
	}
	private static final String BASE = snap(new CancelAllWorld().normal()).version();
	private static void conflict(CancelAllWorld w, HttpStatus status, String code) {
		assertThatThrownBy(() -> snap(w)).isInstanceOfSatisfying(WorkCancellationAllException.class, e -> {
			assertThat(e.status()).isEqualTo(status);
			assertThat(e.code()).isEqualTo(code);
		});
	}

	@Test
	@DisplayName("기본 명단: 64자 16진수, 집계 확정 2·기존 취소 1·대기 1, 항목은 현재 회차 ID 순(과거 회차 제외)")
	void baseline() {
		var s = snap(new CancelAllWorld().normal());
		assertThat(s.version()).matches("[0-9a-f]{64}");
		assertThat(s.confirmedCount()).isEqualTo(2);
		assertThat(s.alreadyCancelledCount()).isEqualTo(1);
		assertThat(s.pendingCount()).isEqualTo(1);
		assertThat(s.entries()).extracting(e -> e.application().getId()).containsExactly(8001L, 8002L, 8003L, 8004L, 8005L);
		assertThat(s.entries()).extracting(WorkCancellationAllTargets.Entry::workStatus)
			.containsExactly("CONFIRMED", "CONFIRMED", "CANCELLED", "PENDING", "NOT_SELECTED");
	}

	@Test
	@DisplayName("입력 순서가 달라도 같은 명단이면 같은 값, 반복 계산도 같은 값")
	void orderIndependent() {
		var w = new CancelAllWorld().normal();
		var apps = new ArrayList<>(w.apps.stream().filter(a -> a.isCurrent()).toList());
		Collections.reverse(apps);
		var assigned = new ArrayList<>(w.assignments.stream().filter(a -> a.getId() != 6990).toList());
		Collections.reverse(assigned);
		assertThat(WorkCancellationAllTargets.snapshot(EMPLOYER, w.schedule, apps, assigned, w.existing).version()).isEqualTo(BASE);
		assertThat(snap(new CancelAllWorld().normal()).version()).isEqualTo(BASE);
	}

	@Test
	@DisplayName("지원 ID·근로자·회차·지원 상태가 바뀌면 값 변경")
	void applicationFields() {
		assertThat(changedBy(w -> ReflectionTestUtils.setField(w.apps.get(3), "workerId", 99L))).isNotEqualTo(BASE);
		assertThat(changedBy(w -> ReflectionTestUtils.setField(w.apps.get(3), "applicationRound", 2))).isNotEqualTo(BASE);
		assertThat(changedBy(w -> ReflectionTestUtils.setField(w.apps.get(3), "id", 8009L))).isNotEqualTo(BASE);
		assertThat(changedBy(w -> ReflectionTestUtils.setField(w.apps.get(3), "status", "NOT_SELECTED"))).isNotEqualTo(BASE);
	}

	@Test
	@DisplayName("확정자 수가 같아도 구성원이 바뀌면 값 변경 (8002 → 8006 교체)")
	void membershipSwap() {
		var swapped = changedBy(w -> {
			w.apps.removeIf(a -> a.getId() == 8002);
			w.assignments.removeIf(a -> a.getId() == 7002);
			w.app(8006, 16, 1, "SELECTED", true); w.confirm(8006, 7006);
		});
		assertThat(swapped).isNotEqualTo(BASE);
	}

	@Test
	@DisplayName("지원 대기자만 추가돼도 값 변경")
	void pendingAdded() {
		assertThat(changedBy(w -> w.app(8007, 17, 1, "PENDING", true))).isNotEqualTo(BASE);
	}

	@Test
	@DisplayName("확정 근무 상태 변화(취소·조기 종료·완료)와 약정 시각 변경도 감지")
	void assignmentState() {
		assertThat(changedBy(w -> w.change(9001, 7001, WorkChange.Type.CANCELLED, 1, null))).isNotEqualTo(BASE);
		assertThat(changedBy(w -> w.change(9001, 7001, WorkChange.Type.EARLY_ENDED, 1, null))).isNotEqualTo(BASE);
		assertThat(changedBy(w -> w.assignments.get(0).complete(LocalDateTime.parse("2026-12-10T09:00"), EMPLOYER))).isNotEqualTo(BASE);
		assertThat(changedBy(w -> ReflectionTestUtils.setField(w.assignments.get(0), "agreedStartAt", LocalDateTime.parse("2026-12-10T08:00")))).isNotEqualTo(BASE);
	}

	@Test
	@DisplayName("일정 조건·상태·버전·날짜 변경 감지")
	void scheduleFields() {
		assertThat(changedBy(w -> ReflectionTestUtils.setField(w.schedule, "status", WorkSchedule.Status.PAUSED))).isNotEqualTo(BASE);
		assertThat(changedBy(w -> ReflectionTestUtils.setField(w.schedule, "termsVersion", 4))).isNotEqualTo(BASE);
		assertThat(changedBy(w -> ReflectionTestUtils.setField(w.schedule, "plannedStartAt", LocalDateTime.parse("2026-12-10T10:00")))).isNotEqualTo(BASE);
		assertThat(changedBy(w -> ReflectionTestUtils.setField(w.schedule, "breakEndAt", LocalDateTime.parse("2026-12-10T13:30")))).isNotEqualTo(BASE);
	}

	@Test
	@DisplayName("기존 취소의 설명·sourceVersion·사유 보완만으로는 값 불변")
	void reasonRevisionIgnored() {
		assertThat(changedBy(w -> {
			var c = w.existing.get(0);
			c.revise(WorkChange.Reason.WEATHER, WorkChange.WeatherReason.WIND, "보완한 설명", LocalDateTime.parse("2026-12-03T00:00"));
		})).isEqualTo(BASE);
	}

	@Test
	@DisplayName("과거 회차는 계산에 넣지 않음 (과거 회차 상태가 바뀌어도 불변)")
	void pastRoundIgnored() {
		assertThat(changedBy(w -> ReflectionTestUtils.setField(w.apps.get(5), "status", "NOT_SELECTED"))).isEqualTo(BASE);
	}

	@Test
	@DisplayName("모순 데이터는 추측하지 않음: SELECTED 근무 없음·PENDING에 근무 있음은 409 WORK_STATE_CONFLICT")
	void contradictoryStates() {
		var w1 = new CancelAllWorld().normal();
		w1.assignments.removeIf(a -> a.getId() == 7001);
		conflict(w1, HttpStatus.CONFLICT, "WORK_STATE_CONFLICT");
		var w2 = new CancelAllWorld().normal();
		w2.confirm(8004, 7004);
		conflict(w2, HttpStatus.CONFLICT, "WORK_STATE_CONFLICT");
		var w3 = new CancelAllWorld().normal();
		w3.app(8008, 18, 1, "CANCELLED_BY_WORKER", true);
		conflict(w3, HttpStatus.CONFLICT, "WORK_STATE_CONFLICT");
	}

	@Test
	@DisplayName("손상 데이터는 503: 과거 회차 혼입·다른 일정·같은 근로자 중복·중복 근무·완료 표시 불일치·완료+변경·유형 없는 변경")
	void corruptedData() {
		var notCurrent = new CancelAllWorld().normal();
		assertThatThrownBy(() -> WorkCancellationAllTargets.snapshot(EMPLOYER, notCurrent.schedule, notCurrent.apps,
			notCurrent.assignments, notCurrent.existing)).isInstanceOfSatisfying(WorkCancellationAllException.class,
			e -> assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
		List<Consumer<CancelAllWorld>> broken = List.of(
			w -> ReflectionTestUtils.setField(w.apps.get(3), "workScheduleId", 202L),
			w -> ReflectionTestUtils.setField(w.apps.get(3), "workerId", 11L),
			w -> w.confirm(8001, 7011),
			w -> ReflectionTestUtils.setField(w.assignments.get(0), "completedAtUtc", LocalDateTime.parse("2026-12-10T09:00")),
			w -> { w.assignments.get(2).complete(LocalDateTime.parse("2026-12-10T09:00"), EMPLOYER); },
			w -> ReflectionTestUtils.setField(w.existing.get(0), "changeType", null),
			w -> w.change(9004, 7003, WorkChange.Type.CANCELLED, 1, "중복"));
		for (var mutation : broken) {
			var w = new CancelAllWorld().normal();
			mutation.accept(w);
			conflict(w, HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
		}
	}
}
