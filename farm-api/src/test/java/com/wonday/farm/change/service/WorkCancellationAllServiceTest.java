package com.wonday.farm.change.service;

import static com.wonday.farm.change.testsupport.CancelAllWorld.EMPLOYER;
import static com.wonday.farm.change.testsupport.CancelAllWorld.KEY;
import static com.wonday.farm.change.testsupport.CancelAllWorld.NOW;
import static com.wonday.farm.change.testsupport.CancelAllWorld.NOW_UTC;
import static com.wonday.farm.change.testsupport.CancelAllWorld.POSTING;
import static com.wonday.farm.change.testsupport.CancelAllWorld.SCHEDULE;
import static com.wonday.farm.change.testsupport.CancelAllWorld.START;
import static com.wonday.farm.change.testsupport.CancelAllWorld.body;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.change.dto.WorkCancellationAllRequest;
import com.wonday.farm.change.dto.WorkCancellationAllResponse;
import com.wonday.farm.change.entity.WorkCancellationReceipt;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.exception.WorkCancellationAllException;
import com.wonday.farm.change.testsupport.CancelAllWorld;
import com.wonday.farm.insurance.exception.InsuranceApiException;
import com.wonday.farm.insurance.testsupport.InsuranceFixtures;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 실제 WorkCancellationAllService·Targets·Codec, 저장소는 mock(CancelAllWorld), Clock은 테스트가 제어한다.
// 직접 생성해 트랜잭션 프록시를 거치지 않는다. 호출 순서·인자·예외 전파는 확인하지만
// 실제 MySQL 행 잠금·교착 방지·동시 요청 직렬화·롤백·UNIQUE/CHECK 제약은 증명하지 않는다.
@DisplayName("CHANGE-05 날짜 전체 취소 서비스 (WorkCancellationAllService)")
class WorkCancellationAllServiceTest {
	private static void expect(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, HttpStatus status, String code) {
		var thrown = catchThrowable(call);
		if (thrown instanceof WorkCancellationAllException e) {
			assertThat(e.status()).isEqualTo(status);
			assertThat(e.code()).isEqualTo(code);
		} else if (thrown instanceof InsuranceApiException e) {
			assertThat(e.status()).isEqualTo(status);
			assertThat(e.code()).isEqualTo(code);
		} else {
			throw new AssertionError("예상: " + code + ", 실제: " + thrown, thrown);
		}
	}
	private static void noWrites(CancelAllWorld w) {
		verify(w.changes, never()).saveAndFlush(any());
		verify(w.versions, never()).saveAllAndFlush(any());
		verify(w.receipts, never()).saveAndFlush(any());
		assertThat(w.savedChanges).isEmpty();
	}
	private static WorkCancellationAllResponse cancel(CancelAllWorld w, String key, WorkCancellationAllRequest request) {
		return w.service.cancel(EMPLOYER, POSTING, SCHEDULE, key, request);
	}

	@Nested
	@DisplayName("사전 확인 GET")
	class Preview {
		@Test
		@DisplayName("현재 회차 명단·집계·상태·확인값, 과거 회차 제외, 잠금·스트림·성공 기록·Clock 미사용")
		void preview() {
			var w = new CancelAllWorld().normal();
			var result = w.service.preview(EMPLOYER, POSTING, SCHEDULE);
			assertThat(result.jobPostingId()).isEqualTo(POSTING);
			assertThat(result.workScheduleId()).isEqualTo(SCHEDULE);
			assertThat(result.workDate()).isEqualTo(LocalDate.parse("2026-12-10"));
			assertThat(result.recruitmentStatus()).isEqualTo(WorkSchedule.Status.OPEN);
			assertThat(result.targetsVersion()).matches("[0-9a-f]{64}");
			assertThat(result.confirmedCount()).isEqualTo(2);
			assertThat(result.alreadyCancelledCount()).isEqualTo(1);
			assertThat(result.pendingCount()).isEqualTo(1);
			assertThat(result.items()).extracting(t -> t.applicationId()).containsExactly(8001L, 8002L, 8003L, 8004L, 8005L);
			assertThat(result.items().get(0)).extracting(t -> t.workerId(), t -> t.applicationRound(), t -> t.applicationStatus(),
				t -> t.assignmentId(), t -> t.workStatus()).containsExactly(11L, 2, "SELECTED", 7001L, "CONFIRMED");
			assertThat(result.items().get(3).assignmentId()).isNull();
			assertThat(result.items().get(4).workStatus()).isEqualTo("NOT_SELECTED");
			verifyNoInteractions(w.requestLocks, w.streams, w.receipts, w.versions, w.changes, w.postings, w.schedules);
			verify(w.targets, never()).findCurrentForUpdate(anyLong());
			assertThat(w.clock.reads).isZero();
			assertThat(w.service.preview(EMPLOYER, POSTING, SCHEDULE).targetsVersion()).isEqualTo(result.targetsVersion());
		}

		@Test
		@DisplayName("고용주 역할(DB)만: 회원 없음·근로자·알 수 없는 역할은 AccessDenied, 타인·다른 공고 일정은 404")
		void permissions() {
			var w = new CancelAllWorld().normal();
			for (var member : List.of(Optional.<com.wonday.farm.member.Member>empty(), Optional.of(SelectionFixtures.member(EMPLOYER, MemberRole.WORKER)),
					Optional.of(SelectionFixtures.memberWithRole(EMPLOYER, "ADMIN")))) {
				given(w.members.findById(EMPLOYER)).willReturn(member);
				assertThatThrownBy(() -> w.service.preview(EMPLOYER, POSTING, SCHEDULE)).isInstanceOf(AccessDeniedException.class);
			}
			verifyNoInteractions(w.targets);
			given(w.members.findById(99L)).willReturn(Optional.of(SelectionFixtures.member(99L, MemberRole.EMPLOYER)));
			expect(() -> w.service.preview(99L, POSTING, SCHEDULE), HttpStatus.NOT_FOUND, "WORK_SCHEDULE_NOT_FOUND");
			given(w.members.findById(EMPLOYER)).willReturn(Optional.of(SelectionFixtures.member(EMPLOYER, MemberRole.EMPLOYER)));
			expect(() -> w.service.preview(EMPLOYER, 102L, SCHEDULE), HttpStatus.NOT_FOUND, "WORK_SCHEDULE_NOT_FOUND");
			expect(() -> w.service.preview(0, POSTING, SCHEDULE), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
		}

		@Test
		@DisplayName("REMOVED도 조회는 가능 (새 취소는 별도로 409)")
		void removedPreview() {
			var w = new CancelAllWorld().normal();
			ReflectionTestUtils.setField(w.schedule, "status", WorkSchedule.Status.REMOVED);
			assertThat(w.service.preview(EMPLOYER, POSTING, SCHEDULE).recruitmentStatus()).isEqualTo(WorkSchedule.Status.REMOVED);
		}
	}

	@Nested
	@DisplayName("최초 전체 취소")
	class FirstCancel {
		@Test
		@DisplayName("기본 사례: 새 취소 2·기존 취소 1·미선정 1, CLOSED, 결과 항목 ID 순, 공통 시각 +09:00·마이크로초")
		void normal() {
			var w = new CancelAllWorld().normal();
			var result = cancel(w, KEY, w.rain());
			assertThat(result.jobPostingId()).isEqualTo(POSTING);
			assertThat(result.recruitmentStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
			assertThat(result.newlyCancelledCount()).isEqualTo(2);
			assertThat(result.alreadyCancelledCount()).isEqualTo(1);
			assertThat(result.notSelectedCount()).isEqualTo(1);
			assertThat(result.items()).extracting(WorkCancellationAllResponse.Item::assignmentId).containsExactly(7001L, 7002L);
			var at = OffsetDateTime.parse("2026-12-05T12:04:05.123456+09:00");
			for (var item : result.items()) {
				assertThat(item.changeType()).isEqualTo(WorkChange.Type.CANCELLED);
				assertThat(item.sourceVersion()).isEqualTo("1");
				assertThat(item.effectiveAt()).isEqualTo(at);
				assertThat(item.recordedAt()).isEqualTo(at);
				assertThat(item.updatedAt()).isEqualTo(at);
			}
			assertThat(result.items()).extracting(WorkCancellationAllResponse.Item::changeId)
				.containsExactlyElementsOf(w.savedChanges.stream().map(WorkChange::getId).toList());
			assertThat(w.schedule.getStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
			assertThat(w.schedule.getTermsVersion()).isEqualTo(3);
			assertThat(ReflectionTestUtils.getField(w.schedule, "cancelledAt")).isNull();
			assertThat(w.clock.reads).isEqualTo(1);
		}

		@Test
		@DisplayName("개인별 WorkChange·보험 버전: 새 취소마다 1건, 공통 시각, 근로자 스트림 순번 +1, 시간대 GMT+9")
		void changesAndVersions() {
			var w = new CancelAllWorld().normal();
			w.streamByWorker.put(11L, InsuranceFixtures.stream(11, 40));
			cancel(w, KEY, w.rain());
			assertThat(w.savedChanges).hasSize(2).allSatisfy(c -> {
				assertThat(c.getChangeType()).isEqualTo(WorkChange.Type.CANCELLED);
				assertThat(c.getActorId()).isEqualTo(EMPLOYER);
				assertThat(c.getReasonCode()).isEqualTo(WorkChange.Reason.WEATHER);
				assertThat(c.getWeatherReasonCode()).isEqualTo(WorkChange.WeatherReason.RAIN);
				assertThat(c.getReasonDetail()).isEqualTo("강수로 전체 취소");
				assertThat(c.getEffectiveAt()).isEqualTo(NOW_UTC);
				assertThat(c.getRecordedAt()).isEqualTo(NOW_UTC);
				assertThat(c.getUpdatedAt()).isEqualTo(NOW_UTC);
				assertThat(c.getSourceVersion()).isEqualTo(1);
			});
			assertThat(w.savedChanges).extracting(WorkChange::getAssignmentId).containsExactly(7001L, 7002L);
			assertThat(w.savedVersions).hasSize(2);
			var v1 = w.savedVersions.get(0);
			assertThat(v1.getWorkerId()).isEqualTo(11);
			assertThat(v1.getSequenceNo()).isEqualTo(41);
			assertThat(v1.getChangeId()).isEqualTo(w.savedChanges.get(0).getId());
			assertThat(v1.getAssignmentId()).isEqualTo(7001);
			assertThat(v1.getEventTimeZone()).isEqualTo("GMT+9");
			var v2 = w.savedVersions.get(1);
			assertThat(v2.getWorkerId()).isEqualTo(12);
			assertThat(v2.getSequenceNo()).isEqualTo(1);
			assertThat(v2.getAssignmentId()).isEqualTo(7002);
			assertThat(w.streamByWorker.get(11L).getLastSequence()).isEqualTo(41);
		}

		@Test
		@DisplayName("기존 취소(7003)의 사유·시각·버전 유지, 과거 회차(7990·6990)·기존 미선정(8005) 유지, 대기자(8004)만 WORK_CANCELLED")
		void preservesOthers() {
			var w = new CancelAllWorld().normal();
			var old = w.existing.get(0);
			cancel(w, KEY, w.rain());
			assertThat(old.getReasonCode()).isEqualTo(WorkChange.Reason.OTHER);
			assertThat(old.getReasonDetail()).isEqualTo("개인 사정");
			assertThat(old.getSourceVersion()).isEqualTo(2);
			assertThat(old.getEffectiveAt()).isEqualTo(LocalDateTime.parse("2026-12-01T00:00:00.000001"));
			assertThat(w.savedChanges).extracting(WorkChange::getAssignmentId).doesNotContain(7003L, 6990L);
			var pending = w.apps.stream().filter(a -> a.getId() == 8004).findFirst().orElseThrow();
			assertThat(pending.getStatus()).isEqualTo("NOT_SELECTED");
			assertThat(pending.getNotSelectedReasonCode()).isEqualTo("WORK_CANCELLED");
			var oldNotSelected = w.apps.stream().filter(a -> a.getId() == 8005).findFirst().orElseThrow();
			assertThat(oldNotSelected.getStatus()).isEqualTo("NOT_SELECTED");
			assertThat(oldNotSelected.getNotSelectedReasonCode()).isNull();
			var past = w.apps.stream().filter(a -> a.getId() == 7990).findFirst().orElseThrow();
			assertThat(past.getStatus()).isEqualTo("SELECTED");
			assertThat(w.apps.stream().filter(a -> a.getId() == 8001).findFirst().orElseThrow().getStatus()).isEqualTo("SELECTED");
		}

		@ParameterizedTest
		@EnumSource(value = WorkSchedule.Status.class, names = {"OPEN", "PAUSED", "CLOSED"})
		@DisplayName("OPEN·PAUSED·CLOSED 모두 허용 → CLOSED")
		void statuses(WorkSchedule.Status status) {
			var w = new CancelAllWorld().normal();
			ReflectionTestUtils.setField(w.schedule, "status", status);
			var result = cancel(w, KEY, w.rain());
			assertThat(result.recruitmentStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
			assertThat(result.newlyCancelledCount()).isEqualTo(2);
		}

		@Test
		@DisplayName("REMOVED는 새 요청 409 RECRUITMENT_CANCELLED, 잠금·쓰기 없음")
		void removed() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			ReflectionTestUtils.setField(w.schedule, "status", WorkSchedule.Status.REMOVED);
			expect(() -> cancel(w, KEY, request), HttpStatus.CONFLICT, "RECRUITMENT_CANCELLED");
			verify(w.targets, never()).findCurrentForUpdate(anyLong());
			noWrites(w);
			assertThat(w.clock.reads).isZero();
		}

		@Test
		@DisplayName("확정자 없음: 200·새 취소 0·빈 items·CLOSED, 보험 버전 저장 없음, 성공 기록은 저장")
		void empty() {
			var w = new CancelAllWorld();
			var result = cancel(w, KEY, w.rain());
			assertThat(result.newlyCancelledCount()).isZero();
			assertThat(result.items()).isEmpty();
			assertThat(result.alreadyCancelledCount()).isZero();
			assertThat(result.notSelectedCount()).isZero();
			assertThat(result.recruitmentStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
			verify(w.versions, never()).saveAllAndFlush(any());
			verify(w.changes, never()).saveAndFlush(any());
			assertThat(w.storedReceipts).hasSize(1);
			verify(w.targets, never()).findAssignmentReferences(any());
		}

		@Test
		@DisplayName("전원 이미 취소: 200·새 취소 0·기존 취소 2, 새 변경·버전 없음")
		void allCancelled() {
			var w = new CancelAllWorld();
			w.app(8001, 11, 1, "SELECTED", true); w.confirm(8001, 7001); w.change(9001, 7001, WorkChange.Type.CANCELLED, 1, null);
			w.app(8002, 12, 1, "SELECTED", true); w.confirm(8002, 7002); w.change(9002, 7002, WorkChange.Type.CANCELLED, 3, "보완");
			var result = cancel(w, KEY, w.rain());
			assertThat(result.newlyCancelledCount()).isZero();
			assertThat(result.alreadyCancelledCount()).isEqualTo(2);
			assertThat(result.items()).isEmpty();
			assertThat(w.savedChanges).isEmpty();
			verify(w.versions, never()).saveAllAndFlush(any());
		}

		@Test
		@DisplayName("약정 시작 1ns 전은 허용, 정확히 시작·이후는 전체 409 WORK_ALREADY_STARTED (쓰기 없음)")
		void startBoundary() {
			var ok = new CancelAllWorld().normal();
			ok.clock.now = START.minusNanos(1);
			var result = cancel(ok, KEY, ok.rain());
			assertThat(result.newlyCancelledCount()).isEqualTo(2);
			// 비교는 절삭 전 시각, 저장은 마이크로초 절삭
			assertThat(ok.savedChanges.get(0).getEffectiveAt()).isEqualTo(LocalDateTime.parse("2026-12-09T23:59:59.999999"));
			for (var at : List.of(START, START.plusNanos(1), START.plusSeconds(3600))) {
				var w = new CancelAllWorld().normal();
				var request = w.rain();
				w.clock.now = at;
				expect(() -> cancel(w, KEY, request), HttpStatus.CONFLICT, "WORK_ALREADY_STARTED");
				noWrites(w);
				assertThat(w.schedule.getStatus()).isEqualTo(WorkSchedule.Status.OPEN);
				assertThat(w.apps.stream().filter(a -> a.getId() == 8004).findFirst().orElseThrow().getStatus()).isEqualTo("PENDING");
			}
		}

		@Test
		@DisplayName("한 명만 이미 시작해도 전체 409 (일부 처리 없음)")
		void oneStarted() {
			var w = new CancelAllWorld().normal();
			ReflectionTestUtils.setField(w.assignments.get(1), "agreedStartAt", LocalDateTime.parse("2026-12-05T12:00")); // 03:00Z < NOW
			var request = w.rain();
			expect(() -> cancel(w, KEY, request), HttpStatus.CONFLICT, "WORK_ALREADY_STARTED");
			noWrites(w);
		}

		@Test
		@DisplayName("일정 예정 시각이 아니라 확정 근무 약정 시각 기준 (양방향)")
		void agreedTimeBasis() {
			// 일정은 미래로 바뀌었지만 약정은 이미 시작 → 409
			var started = new CancelAllWorld().normal();
			for (var a : started.assignments) ReflectionTestUtils.setField(a, "agreedStartAt", LocalDateTime.parse("2026-12-05T12:00"));
			ReflectionTestUtils.setField(started.schedule, "plannedStartAt", LocalDateTime.parse("2026-12-20T09:00"));
			var r1 = started.rain();
			expect(() -> cancel(started, KEY, r1), HttpStatus.CONFLICT, "WORK_ALREADY_STARTED");
			// 일정은 과거로 바뀌었지만 약정은 미래 → 허용
			var future = new CancelAllWorld().normal();
			ReflectionTestUtils.setField(future.schedule, "plannedStartAt", LocalDateTime.parse("2026-12-01T09:00"));
			assertThat(cancel(future, KEY, future.rain()).newlyCancelledCount()).isEqualTo(2);
		}

		@Test
		@DisplayName("조기 종료·완료 근무가 하나라도 있으면 전체 409 WORK_ALREADY_FINISHED, Clock·쓰기 없음")
		void finished() {
			var early = new CancelAllWorld().normal();
			early.change(9001, 7001, WorkChange.Type.EARLY_ENDED, 1, null);
			var r1 = early.rain();
			expect(() -> cancel(early, KEY, r1), HttpStatus.CONFLICT, "WORK_ALREADY_FINISHED");
			noWrites(early);
			assertThat(early.clock.reads).isZero();
			var done = new CancelAllWorld().normal();
			done.assignments.get(1).complete(LocalDateTime.parse("2026-12-04T09:00"), EMPLOYER);
			var r2 = done.rain();
			expect(() -> cancel(done, KEY, r2), HttpStatus.CONFLICT, "WORK_ALREADY_FINISHED");
			noWrites(done);
		}

		@Test
		@DisplayName("명단 확인값 불일치는 409 TARGETS_CHANGED: 대기자 추가·새 확정·구성원 교체·일정 조건 변경, Clock·쓰기 없음")
		void targetsChanged() {
			List<java.util.function.Consumer<CancelAllWorld>> mutations = List.of(
				w -> w.app(8007, 17, 1, "PENDING", true),
				w -> { ReflectionTestUtils.setField(w.apps.get(3), "status", "SELECTED"); w.confirm(8004, 7004); },
				w -> { w.apps.removeIf(a -> a.getId() == 8002); w.assignments.removeIf(a -> a.getId() == 7002);
					w.app(8006, 16, 1, "SELECTED", true); w.confirm(8006, 7006); },
				w -> ReflectionTestUtils.setField(w.schedule, "termsVersion", 4),
				w -> ReflectionTestUtils.setField(w.schedule, "status", WorkSchedule.Status.PAUSED));
			for (var mutation : mutations) {
				var w = new CancelAllWorld().normal();
				var request = w.rain();
				mutation.accept(w);
				expect(() -> cancel(w, KEY, request), HttpStatus.CONFLICT, "WORK_CANCELLATION_TARGETS_CHANGED");
				noWrites(w);
				assertThat(w.clock.reads).isZero();
			}
		}

		@Test
		@DisplayName("기존 취소 사유 보완(설명·sourceVersion)만으로는 409 아님")
		void revisedReasonIsNotTargetChange() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			w.existing.get(0).revise(WorkChange.Reason.WEATHER, WorkChange.WeatherReason.WIND, "보완", LocalDateTime.parse("2026-12-03T00:00"));
			assertThat(cancel(w, KEY, request).newlyCancelledCount()).isEqualTo(2);
		}

		@Test
		@DisplayName("대문자 확인값도 같은 값으로 처리")
		void uppercaseVersion() {
			var w = new CancelAllWorld().normal();
			assertThat(cancel(w, KEY, body(w.version().toUpperCase(), "OTHER", null, null)).newlyCancelledCount()).isEqualTo(2);
		}

		@Test
		@DisplayName("잠금 순서: 요청 잠금 → 공고 → 일정 → 성공 기록 조회 → 현재 지원 → 근무 참조 → 스트림(근로자 오름차순) → 근무 → 변경 → Clock → 저장")
		void lockOrder() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			org.mockito.Mockito.clearInvocations(w.targets, w.members); // 요청 준비용 preview 호출 기록 제거
			var clock = mock(Clock.class);
			given(clock.instant()).willReturn(NOW);
			var service = new WorkCancellationAllService(w.members, w.postings, w.schedules, w.targets, w.requestLocks, w.receipts,
				w.streams, w.changes, w.versions, w.codec, clock);
			service.cancel(EMPLOYER, POSTING, SCHEDULE, KEY, request);
			var order = inOrder(w.members, w.requestLocks, w.postings, w.schedules, w.receipts, w.targets, w.streams, clock, w.changes, w.versions);
			order.verify(w.members).findById(EMPLOYER);
			order.verify(w.requestLocks).ensureExists(EMPLOYER);
			order.verify(w.requestLocks).lockEmployer(EMPLOYER);
			order.verify(w.postings).findOwnedForUpdate(POSTING, EMPLOYER);
			order.verify(w.schedules).findByIdAndJobPosting_Id(SCHEDULE, POSTING);
			order.verify(w.receipts).findByEmployerIdAndRequestKey(EMPLOYER, KEY);
			order.verify(w.targets).findCurrentForUpdate(SCHEDULE);
			order.verify(w.targets).findAssignmentReferences(any());
			for (long worker : List.of(11L, 12L, 13L)) {
				order.verify(w.streams).ensureExists(worker);
				order.verify(w.streams).lockWorker(worker);
			}
			order.verify(w.targets).findAssignmentsForUpdate(any());
			order.verify(w.targets).findChangesForUpdate(any());
			order.verify(clock).instant();
			order.verify(w.changes, org.mockito.Mockito.times(2)).saveAndFlush(any());
			order.verify(w.versions).saveAllAndFlush(any());
			order.verify(w.receipts).saveAndFlush(any());
			verify(w.targets, never()).findAssignments(any());
			verify(w.streams, never()).lockWorker(11L + 1000);
		}

		@Test
		@DisplayName("근무 참조와 잠근 근무가 다르면 409 WORK_STATE_CONFLICT")
		void referenceMismatch() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			org.mockito.BDDMockito.willReturn(List.of(w.assignments.get(0))).given(w.targets).findAssignmentsForUpdate(any());
			expect(() -> cancel(w, KEY, request), HttpStatus.CONFLICT, "WORK_STATE_CONFLICT");
			noWrites(w);
		}

		@Test
		@DisplayName("잠금 실패: 요청 잠금·스트림 없음은 503, 공고·일정 없음은 404")
		void lockFailures() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			given(w.requestLocks.lockEmployer(EMPLOYER)).willReturn(Optional.empty());
			expect(() -> cancel(w, KEY, request), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			verifyNoInteractions(w.postings);
			var w2 = new CancelAllWorld().normal();
			var r2 = w2.rain();
			given(w2.postings.findOwnedForUpdate(POSTING, EMPLOYER)).willReturn(Optional.empty());
			expect(() -> cancel(w2, KEY, r2), HttpStatus.NOT_FOUND, "JOB_POSTING_NOT_FOUND");
			verifyNoInteractions(w2.schedules);
			var w3 = new CancelAllWorld().normal();
			var r3 = w3.rain();
			expect(() -> w3.service.cancel(EMPLOYER, POSTING, 202, KEY, r3), HttpStatus.NOT_FOUND, "WORK_SCHEDULE_NOT_FOUND");
			var w4 = new CancelAllWorld().normal();
			var r4 = w4.rain();
			given(w4.streams.lockWorker(12L)).willReturn(Optional.empty());
			expect(() -> cancel(w4, KEY, r4), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			verify(w4.targets, never()).findAssignmentsForUpdate(any());
			noWrites(w4);
		}

		@Test
		@DisplayName("고용주 역할(DB)·입력 검증은 잠금 전")
		void roleAndInputFirst() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			given(w.members.findById(EMPLOYER)).willReturn(Optional.of(SelectionFixtures.member(EMPLOYER, MemberRole.WORKER)));
			assertThatThrownBy(() -> cancel(w, KEY, request)).isInstanceOf(AccessDeniedException.class);
			expect(() -> cancel(w, "not-a-uuid", request), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			expect(() -> cancel(w, KEY, body("x", "OTHER", null, null)), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			verifyNoInteractions(w.requestLocks, w.postings, w.receipts, w.streams);
		}

		@Test
		@DisplayName("발행 순번 소진: 증가 여유가 없으면 409 SEQUENCE_EXHAUSTED, 쓰기·상태 변경 없음 / 정확히 MAX까지는 허용")
		void sequenceExhausted() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			w.streamByWorker.put(11L, InsuranceFixtures.stream(11, Long.MAX_VALUE));
			expect(() -> cancel(w, KEY, request), HttpStatus.CONFLICT, "WORK_CHANGE_SEQUENCE_EXHAUSTED");
			noWrites(w);
			assertThat(w.schedule.getStatus()).isEqualTo(WorkSchedule.Status.OPEN);
			var edge = new CancelAllWorld().normal();
			edge.streamByWorker.put(11L, InsuranceFixtures.stream(11, Long.MAX_VALUE - 1));
			cancel(edge, KEY, edge.rain());
			assertThat(edge.savedVersions.get(0).getSequenceNo()).isEqualTo(Long.MAX_VALUE);
		}

		@Test
		@DisplayName("저장 실패(변경·버전·성공 기록)는 전파되어 성공으로 반환하지 않음 (실제 롤백은 미검증)")
		void saveFailures() {
			var a = new CancelAllWorld().normal();
			var r1 = a.rain();
			willThrow(new DataIntegrityViolationException("dup")).given(a.changes).saveAndFlush(any());
			assertThatThrownBy(() -> cancel(a, KEY, r1)).isInstanceOf(DataIntegrityViolationException.class);
			verify(a.receipts, never()).saveAndFlush(any());
			var b = new CancelAllWorld().normal();
			var r2 = b.rain();
			willThrow(new DataAccessResourceFailureException("down")).given(b.versions).saveAllAndFlush(any());
			assertThatThrownBy(() -> cancel(b, KEY, r2)).isInstanceOf(DataAccessResourceFailureException.class);
			verify(b.receipts, never()).saveAndFlush(any());
			var c = new CancelAllWorld().normal();
			var r3 = c.rain();
			willThrow(new DataIntegrityViolationException("dup key")).given(c.receipts).saveAndFlush(any());
			assertThatThrownBy(() -> cancel(c, KEY, r3)).isInstanceOf(DataIntegrityViolationException.class);
		}

		@Test
		@DisplayName("약정 시간대 해석 불가는 503, 쓰기 없음")
		void brokenZone() {
			var w = new CancelAllWorld().normal();
			ReflectionTestUtils.setField(w.assignments.get(0), "agreedTimeZone", "Mars/Base");
			var request = w.rain();
			expect(() -> cancel(w, KEY, request), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			noWrites(w);
		}

		@Test
		@DisplayName("성공 기록: 고용주·정규화 키·공고·일정·요청 지문·응답 본문·UTC 시각")
		void receiptContents() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			var result = cancel(w, KEY.toUpperCase(), request);
			var receipt = w.storedReceipts.getFirst();
			assertThat(receipt.getEmployerId()).isEqualTo(EMPLOYER);
			assertThat(receipt.getRequestKey()).isEqualTo(KEY);
			assertThat(receipt.getJobPostingId()).isEqualTo(POSTING);
			assertThat(receipt.getWorkScheduleId()).isEqualTo(SCHEDULE);
			assertThat(receipt.getRequestFingerprint()).matches("[0-9a-f]{64}");
			assertThat(receipt.getCreatedAtUtc()).isEqualTo(NOW_UTC);
			assertThat(w.codec.decode(receipt.getResponsePayload())).isEqualTo(result);
		}
	}

	@Nested
	@DisplayName("요청 재처리")
	class Replay {
		@Test
		@DisplayName("같은 고용주·키·정규화된 같은 요청: 최초 응답 그대로, 새 변경·버전·순번·Clock 없음")
		void sameRequest() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			var first = cancel(w, KEY, request);
			int reads = w.clock.reads;
			long seq = w.streamByWorker.get(11L).getLastSequence();
			var again = cancel(w, KEY.toUpperCase(), body(request.expectedTargetsVersion().toUpperCase(), "WEATHER", "RAIN", "  강수로 전체 취소 "));
			assertThat(again).isEqualTo(first);
			assertThat(w.clock.reads).isEqualTo(reads);
			assertThat(w.savedChanges).hasSize(2);
			assertThat(w.savedVersions).hasSize(2);
			assertThat(w.storedReceipts).hasSize(1);
			assertThat(w.streamByWorker.get(11L).getLastSequence()).isEqualTo(seq);
		}

		@Test
		@DisplayName("최초 성공 뒤 명단·모집 상태(REMOVED)·시작 시각 경과·사유 보완이 있어도 같은 요청은 최초 결과")
		void replayIgnoresLaterState() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			var first = cancel(w, KEY, request);
			w.app(8009, 19, 1, "PENDING", true);
			ReflectionTestUtils.setField(w.schedule, "status", WorkSchedule.Status.REMOVED);
			w.clock.now = START.plusSeconds(86400 * 30);
			w.savedChanges.get(0).revise(WorkChange.Reason.OTHER, null, "보완", LocalDateTime.parse("2026-12-06T00:00"));
			assertThat(cancel(w, KEY, request)).isEqualTo(first);
			assertThat(w.savedChanges).hasSize(2);
		}

		@Test
		@DisplayName("같은 키에 다른 확인값(최신 명단 값 포함)·사유·기상·설명·날짜는 409 IDEMPOTENCY_KEY_CONFLICT")
		void conflicts() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			cancel(w, KEY, request);
			var latest = w.version();
			assertThat(latest).isNotEqualTo(request.expectedTargetsVersion());
			for (var other : List.of(body(latest, "WEATHER", "RAIN", "강수로 전체 취소"), body(request.expectedTargetsVersion(), "OTHER", null, "강수로 전체 취소"),
					body(request.expectedTargetsVersion(), "WEATHER", "WIND", "강수로 전체 취소"), body(request.expectedTargetsVersion(), "WEATHER", "RAIN", "다른 설명"),
					body(request.expectedTargetsVersion(), "WEATHER", "RAIN", null))) {
				expect(() -> cancel(w, KEY, other), HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT");
			}
			// 다른 일정(같은 공고 소유) → 같은 키 409
			var otherSchedule = SelectionFixtures.schedule(w.posting, WorkSchedule.Status.OPEN, 3);
			ReflectionTestUtils.setField(otherSchedule, "id", 202L);
			given(w.schedules.findByIdAndJobPosting_Id(202L, POSTING)).willReturn(Optional.of(otherSchedule));
			expect(() -> w.service.cancel(EMPLOYER, POSTING, 202L, KEY, request), HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT");
			assertThat(w.savedChanges).hasSize(2);
			assertThat(w.storedReceipts).hasSize(1);
		}

		@Test
		@DisplayName("다른 고용주의 같은 UUID는 별개: 조회 키가 고용주별, 기존 기록을 돌려주지 않음")
		void employerScoped() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			cancel(w, KEY, request);
			long other = 20L;
			given(w.members.findById(other)).willReturn(Optional.of(SelectionFixtures.member(other, MemberRole.EMPLOYER)));
			expect(() -> w.service.cancel(other, POSTING, SCHEDULE, KEY, request), HttpStatus.NOT_FOUND, "JOB_POSTING_NOT_FOUND");
			verify(w.receipts, never()).findByEmployerIdAndRequestKey(other, KEY);
			// 다른 고용주 소유의 공고로 바꿔도 첫 고용주의 기록은 조회 대상이 아님
			// (가상 세계는 저장한 새 취소를 다시 읽지 않으므로 집계 값은 비교하지 않는다)
			given(w.postings.findOwnedForUpdate(POSTING, other)).willReturn(Optional.of(w.posting));
			given(w.targets.findOwnedSchedule(other, POSTING, SCHEDULE)).willReturn(Optional.of(w.schedule));
			var otherVersion = w.service.preview(other, POSTING, SCHEDULE).targetsVersion();
			var result = w.service.cancel(other, POSTING, SCHEDULE, KEY, body(otherVersion, "OTHER", null, null));
			assertThat(result.recruitmentStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
			verify(w.receipts).findByEmployerIdAndRequestKey(other, KEY);
			assertThat(w.storedReceipts).extracting(WorkCancellationReceipt::getEmployerId).containsExactly(EMPLOYER, other);
		}

		@Test
		@DisplayName("재요청에서도 현재 권한·소유권 확인: 역할 상실 403, 공고 소유 상실 404")
		void replayStillChecksOwnership() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			cancel(w, KEY, request);
			given(w.postings.findOwnedForUpdate(POSTING, EMPLOYER)).willReturn(Optional.empty());
			expect(() -> cancel(w, KEY, request), HttpStatus.NOT_FOUND, "JOB_POSTING_NOT_FOUND");
			given(w.members.findById(EMPLOYER)).willReturn(Optional.of(SelectionFixtures.member(EMPLOYER, MemberRole.WORKER)));
			assertThatThrownBy(() -> cancel(w, KEY, request)).isInstanceOf(AccessDeniedException.class);
		}

		@Test
		@DisplayName("손상된 성공 기록은 200으로 반환하지 않음 (JSON 손상·필드 불일치)")
		void corruptedReceipt() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			cancel(w, KEY, request);
			var original = w.storedReceipts.getFirst();
			var good = w.codec.decode(original.getResponsePayload());
			List<String> payloads = List.of("{",
				w.codec.encode(new WorkCancellationAllResponse(POSTING + 1, SCHEDULE, WorkSchedule.Status.CLOSED, 2, 1, 1, good.items())),
				w.codec.encode(new WorkCancellationAllResponse(POSTING, SCHEDULE + 1, WorkSchedule.Status.CLOSED, 2, 1, 1, good.items())),
				w.codec.encode(new WorkCancellationAllResponse(POSTING, SCHEDULE, WorkSchedule.Status.OPEN, 2, 1, 1, good.items())),
				w.codec.encode(new WorkCancellationAllResponse(POSTING, SCHEDULE, WorkSchedule.Status.CLOSED, 3, 1, 1, good.items())),
				w.codec.encode(new WorkCancellationAllResponse(POSTING, SCHEDULE, WorkSchedule.Status.CLOSED, 2, -1, 1, good.items())),
				w.codec.encode(new WorkCancellationAllResponse(POSTING, SCHEDULE, WorkSchedule.Status.CLOSED, 2, 1, -1, good.items())),
				"{\"jobPostingId\":101,\"workScheduleId\":201,\"recruitmentStatus\":\"CLOSED\",\"newlyCancelledCount\":0,\"alreadyCancelledCount\":0,\"notSelectedCount\":0}",
				"null");
			for (var payload : payloads) {
				var broken = new WorkCancellationReceipt(EMPLOYER, KEY, POSTING, SCHEDULE, original.getRequestFingerprint(), payload, NOW_UTC);
				w.storedReceipts.set(0, broken);
				var thrown = catchThrowable(() -> cancel(w, KEY, request));
				assertThat(thrown).as(payload).isNotNull().isNotInstanceOf(WorkCancellationAllException.class);
			}
			assertThat(w.savedChanges).hasSize(2);
		}

		@Test
		@DisplayName("재요청은 성공 기록을 삭제·갱신하지 않음 (delete·추가 save 없음)")
		void noExpiry() {
			var w = new CancelAllWorld().normal();
			var request = w.rain();
			cancel(w, KEY, request);
			cancel(w, KEY, request);
			cancel(w, KEY, request);
			verify(w.receipts, never()).delete(any());
			verify(w.receipts, never()).deleteAll();
			verify(w.receipts, never()).deleteById(anyLong());
			verify(w.receipts, org.mockito.Mockito.times(1)).saveAndFlush(any());
		}
	}

	@Test
	@DisplayName("트랜잭션 선언: preview readOnly·REPEATABLE_READ, cancel READ_COMMITTED (실제 프록시·롤백 미검증)")
	void transactions() throws Exception {
		Method preview = WorkCancellationAllService.class.getMethod("preview", long.class, long.class, long.class);
		Method cancel = WorkCancellationAllService.class.getMethod("cancel", long.class, long.class, long.class, String.class, WorkCancellationAllRequest.class);
		assertThat(preview.getAnnotation(Transactional.class).readOnly()).isTrue();
		assertThat(preview.getAnnotation(Transactional.class).isolation()).isEqualTo(Isolation.REPEATABLE_READ);
		assertThat(cancel.getAnnotation(Transactional.class).readOnly()).isFalse();
		assertThat(cancel.getAnnotation(Transactional.class).isolation()).isEqualTo(Isolation.READ_COMMITTED);
		assertThat(cancel.getAnnotation(Transactional.class).noRollbackFor()).isEmpty();
	}

	@Test
	@DisplayName("시각 보조: NOW 상수 확인")
	void constants() { assertThat(Instant.parse("2026-12-05T03:04:05.123456789Z")).isEqualTo(NOW); }
}
