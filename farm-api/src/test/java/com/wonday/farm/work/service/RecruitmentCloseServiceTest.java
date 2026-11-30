package com.wonday.farm.work.service;

import static com.wonday.farm.work.testsupport.RecruitmentCloseWorld.KEY;
import static com.wonday.farm.work.testsupport.RecruitmentCloseWorld.KEY2;
import static com.wonday.farm.work.testsupport.RecruitmentCloseWorld.NOW_UTC;
import static com.wonday.farm.work.testsupport.RecruitmentCloseWorld.body;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Optional;

import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.dto.RecruitmentCloseResponse;
import com.wonday.farm.work.entity.RecruitmentCloseReceipt;
import com.wonday.farm.work.entity.RecruitmentClosure;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import com.wonday.farm.work.testsupport.RecruitmentCloseWorld;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import com.wonday.farm.work.validation.RecruitmentCloseInput;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

// 저장소 mock + 실제 명단·코덱·입력 + 제어 가능한 Clock. mock 호출 순서는 실제 DB 잠금 획득·교착 방지·롤백의 증명이 아니다.
@DisplayName("WORK-05 일반 모집 마감 서비스")
class RecruitmentCloseServiceTest {
	private RecruitmentCloseWorld w;

	@BeforeEach
	void setUp() { w = new RecruitmentCloseWorld().normal(); }

	private static void fails(ThrowingCallable call, HttpStatus status, String code) {
		assertThatThrownBy(call).isInstanceOfSatisfying(RecruitmentCloseException.class, e -> {
			assertThat(e.status()).isEqualTo(status);
			assertThat(e.code()).isEqualTo(code);
		});
	}
	private RecruitmentCloseResponse close(String key) { return w.service.close(w.employer, w.postingId, w.scheduleId, key, w.latest()); }
	private void nothingWritten() {
		verify(w.closures, never()).saveAndFlush(any());
		verify(w.receipts, never()).saveAndFlush(any());
		assertThat(w.find(8004).getStatus()).isEqualTo("PENDING");
		assertThat(w.find(8004).getRecruitmentClosureId()).isNull();
		assertThat(w.schedule.getRecruitmentClosureId()).isNull();
	}

	@Nested
	@DisplayName("사전 명단 확인")
	class Preview {
		@Test
		@DisplayName("일정·상태·확인값·집계·지원 ID 오름차순 items 반환, 잠금 조회·저장·시각 읽기 없음")
		void fields() {
			var p = w.service.preview(w.employer, w.postingId, w.scheduleId);
			assertThat(p.jobPostingId()).isEqualTo(w.postingId);
			assertThat(p.workScheduleId()).isEqualTo(w.scheduleId);
			assertThat(p.workDate()).isEqualTo(SelectionFixtures.DAY);
			assertThat(p.recruitmentStatus()).isEqualTo(WorkSchedule.Status.OPEN);
			assertThat(p.targetsVersion()).matches("[0-9a-f]{64}");
			assertThat(p.confirmedCount()).isEqualTo(2);
			assertThat(p.pendingCount()).isEqualTo(1);
			assertThat(p.items()).extracting(t -> t.applicationId()).containsExactly(8001L, 8002L, 8003L, 8004L, 8005L);
			assertThat(p.items().get(0).applicationRound()).isEqualTo(2);
			assertThat(p.items().get(2).workStatus()).isEqualTo("CANCELLED");
			verify(w.targets, never()).findCurrentForUpdate(anyLong());
			verify(w.targets, never()).findAssignmentsForUpdate(any());
			verify(w.targets, never()).findChangesForUpdate(any());
			verifyNoInteractions(w.requestLocks, w.closures, w.receipts, w.postings, w.schedules);
			assertThat(w.clock.reads).isZero();
		}

		@ParameterizedTest
		@EnumSource(WorkSchedule.Status.class)
		@DisplayName("모든 모집 상태(CLOSED·REMOVED 포함)에서 현재 명단 조회 가능")
		void anyStatus(WorkSchedule.Status status) {
			w.status(status);
			assertThat(w.service.preview(w.employer, w.postingId, w.scheduleId).recruitmentStatus()).isEqualTo(status);
		}

		@Test
		@DisplayName("소유하지 않은 공고·일정은 404 WORK_SCHEDULE_NOT_FOUND, 역할 아님·회원 없음은 AccessDenied, ID 0 이하는 400")
		void guards() {
			fails(() -> w.service.preview(w.employer, w.postingId, 202), HttpStatus.NOT_FOUND, "WORK_SCHEDULE_NOT_FOUND");
			fails(() -> w.service.preview(w.employer, 102, w.scheduleId), HttpStatus.NOT_FOUND, "WORK_SCHEDULE_NOT_FOUND");
			willReturn(Optional.of(SelectionFixtures.member(w.employer, MemberRole.WORKER))).given(w.members).findById(w.employer);
			assertThatThrownBy(() -> w.service.preview(w.employer, w.postingId, w.scheduleId)).isInstanceOf(AccessDeniedException.class);
			assertThatThrownBy(() -> w.service.preview(77, w.postingId, w.scheduleId)).isInstanceOf(AccessDeniedException.class);
			willReturn(Optional.of(SelectionFixtures.memberWithRole(w.employer, "ADMIN"))).given(w.members).findById(w.employer);
			assertThatThrownBy(() -> w.service.preview(w.employer, w.postingId, w.scheduleId)).isInstanceOf(AccessDeniedException.class);
			fails(() -> w.service.preview(0, w.postingId, w.scheduleId), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			fails(() -> w.service.preview(w.employer, -1, w.scheduleId), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			fails(() -> w.service.preview(w.employer, w.postingId, 0), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
		}
	}

	@Nested
	@DisplayName("최초 실제 마감 OPEN·PAUSED → CLOSED")
	class FirstClose {
		@Test
		@DisplayName("OPEN: 응답(+09:00 마이크로초)·이력·대기자 미선정·일정 CLOSED·성공 기록, 시각은 한 번만 읽음")
		void open() {
			var version = w.version();
			var r = w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version));
			assertThat(r.jobPostingId()).isEqualTo(w.postingId);
			assertThat(r.workScheduleId()).isEqualTo(w.scheduleId);
			assertThat(r.recruitmentStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
			assertThat(r.closureId()).isEqualTo(901L);
			assertThat(r.closedAt()).isEqualTo(OffsetDateTime.parse("2026-12-05T12:04:05.123456+09:00"));
			assertThat(r.closedAt().getOffset().getTotalSeconds()).isEqualTo(9 * 3600);
			assertThat(r.confirmedCount()).isEqualTo(2);
			assertThat(r.notSelectedCount()).isEqualTo(1);
			assertThat(w.clock.reads).isEqualTo(1);

			assertThat(w.storedClosures).hasSize(1);
			RecruitmentClosure c = w.storedClosures.get(0);
			assertThat(c.getEmployerId()).isEqualTo(w.employer);
			assertThat(c.getJobPostingId()).isEqualTo(w.postingId);
			assertThat(c.getWorkScheduleId()).isEqualTo(w.scheduleId);
			assertThat(c.getPreviousStatus()).isEqualTo(WorkSchedule.Status.OPEN);
			assertThat(c.getClosedAtUtc()).isEqualTo(NOW_UTC);
			assertThat(c.getConfirmedCount()).isEqualTo(2);
			assertThat(c.getNotSelectedCount()).isEqualTo(1);

			assertThat(w.schedule.getStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
			assertThat(w.schedule.getRecruitmentClosureId()).isEqualTo(901L);
			assertThat(w.schedule.getTermsVersion()).isEqualTo(3);
			assertThat(w.schedule.getCancelledAt()).isNull();

			RecruitmentCloseReceipt receipt = w.storedReceipts.get(0);
			assertThat(w.storedReceipts).hasSize(1);
			assertThat(receipt.getEmployerId()).isEqualTo(w.employer);
			assertThat(receipt.getRequestKey()).isEqualTo(KEY);
			assertThat(receipt.getJobPostingId()).isEqualTo(w.postingId);
			assertThat(receipt.getWorkScheduleId()).isEqualTo(w.scheduleId);
			assertThat(receipt.getClosureId()).isEqualTo(901L);
			assertThat(receipt.getRequestFingerprint()).isEqualTo(RecruitmentCloseInput.fingerprint(w.postingId, w.scheduleId, version));
			assertThat(receipt.getCreatedAtUtc()).isEqualTo(NOW_UTC);
			assertThat(w.codec.decode(receipt.getResponsePayload())).isEqualTo(r);
		}

		@Test
		@DisplayName("현재 회차 PENDING만 NOT_SELECTED·RECRUITMENT_CLOSED·마감 ID, 선정·기존 미선정·과거 회차·지원 당시 정보 유지")
		void onlyPendingChanges() {
			var pendingBefore = w.find(8004);
			var appliedAt = pendingBefore.getAppliedAtUtc();
			close(KEY);
			assertThat(pendingBefore.getStatus()).isEqualTo("NOT_SELECTED");
			assertThat(pendingBefore.getNotSelectedReasonCode()).isEqualTo("RECRUITMENT_CLOSED");
			assertThat(pendingBefore.getRecruitmentClosureId()).isEqualTo(901L);
			assertThat(pendingBefore.getAppliedAtUtc()).isEqualTo(appliedAt);
			assertThat(pendingBefore.getApplicationRound()).isEqualTo(2);
			assertThat(pendingBefore.getAppliedTermsVersion()).isEqualTo(3);
			assertThat(pendingBefore.isCurrent()).isTrue();
			for (long id : new long[] {8001, 8002, 8003}) {
				assertThat(w.find(id).getStatus()).as("" + id).isEqualTo("SELECTED");
				assertThat(w.find(id).getRecruitmentClosureId()).isNull();
				assertThat(w.find(id).getNotSelectedReasonCode()).isNull();
			}
			assertThat(w.find(8005).getNotSelectedReasonCode()).isEqualTo("WORK_CANCELLED");
			assertThat(w.find(8005).getRecruitmentClosureId()).isNull();
			assertThat(w.find(7990).getStatus()).isEqualTo("PENDING");
			assertThat(w.find(7990).getRecruitmentClosureId()).isNull();
			assertThat(w.find(7990).getNotSelectedReasonCode()).isNull();
		}

		@Test
		@DisplayName("확정 근무 ID·약정·완료와 기존 취소 기록(사유·설명·sourceVersion)은 그대로")
		void assignmentsUntouched() {
			var a = w.assignments.get(0);
			var start = a.getAgreedStartAt(); var terms = a.getAgreedTermsVersion(); var wage = a.getAgreedDailyWage();
			var change = w.existing.get(0);
			close(KEY);
			assertThat(w.assignments).extracting(x -> x.getId()).containsExactly(7001L, 7002L, 7003L);
			assertThat(a.getAgreedStartAt()).isEqualTo(start);
			assertThat(a.getAgreedTermsVersion()).isEqualTo(terms);
			assertThat(a.getAgreedDailyWage()).isEqualTo(wage);
			assertThat(w.assignments).allSatisfy(x -> assertThat(x.getCompletedAtUtc()).isNull());
			assertThat(change.getChangeType()).isEqualTo(WorkChange.Type.CANCELLED);
			assertThat(change.getReasonDetail()).isEqualTo("개인 사정");
			assertThat(change.getSourceVersion()).isEqualTo(2);
			assertThat(w.existing).hasSize(1);
		}

		@Test
		@DisplayName("PAUSED에서도 마감, 이전 상태 PAUSED 저장")
		void paused() {
			w.status(WorkSchedule.Status.PAUSED);
			var r = close(KEY);
			assertThat(r.closureId()).isEqualTo(901L);
			assertThat(w.storedClosures.get(0).getPreviousStatus()).isEqualTo(WorkSchedule.Status.PAUSED);
			assertThat(w.schedule.getStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
		}

		@Test
		@DisplayName("예정·약정 시작 이후(시작 정각·종료 이후)에도 마감, 조기 종료·완료 근무 유지·확정 인원 포함")
		void afterStart() {
			w.change(9001, 7001, WorkChange.Type.EARLY_ENDED, 1, "조기 종료");
			w.assignments.get(1).complete(LocalDateTime.parse("2026-12-10T08:00:00"), w.employer);
			w.clock.now = Instant.parse("2026-12-10T00:00:00Z");
			var r = close(KEY);
			assertThat(r.confirmedCount()).isEqualTo(2);
			assertThat(r.notSelectedCount()).isEqualTo(1);
			assertThat(w.assignments.get(1).getCompletedAtUtc()).isEqualTo(LocalDateTime.parse("2026-12-10T08:00:00"));
			assertThat(w.existing).extracting(WorkChange::getChangeType).containsExactly(WorkChange.Type.CANCELLED, WorkChange.Type.EARLY_ENDED);

			var later = new RecruitmentCloseWorld().normal();
			later.clock.now = Instant.parse("2026-12-11T00:00:00.000000999Z");
			var r2 = later.service.close(later.employer, later.postingId, later.scheduleId, KEY, later.latest());
			assertThat(r2.closedAt()).isEqualTo(OffsetDateTime.parse("2026-12-11T09:00:00+09:00"));
		}

		@Test
		@DisplayName("지원·확정 없음: 200·0명, 실제 전환이므로 이력 1건, 근무·변경 잠금 조회 생략")
		void empty() {
			var e = new RecruitmentCloseWorld();
			var r = e.service.close(e.employer, e.postingId, e.scheduleId, KEY, e.latest());
			assertThat(r.closureId()).isEqualTo(901L);
			assertThat(r.confirmedCount()).isZero();
			assertThat(r.notSelectedCount()).isZero();
			assertThat(e.storedClosures).hasSize(1);
			assertThat(e.schedule.getStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
			verify(e.targets, never()).findAssignmentsForUpdate(any());
			verify(e.targets, never()).findChangesForUpdate(any());
		}

		@Test
		@DisplayName("전원 이미 취소·확정자 없음(정원 미달): 200·확정 0·미선정 0, 기존 취소 유지")
		void allCancelled() {
			var e = new RecruitmentCloseWorld();
			e.app(8101, 21, 1, "SELECTED", true); e.confirm(8101, 7101); e.change(9101, 7101, WorkChange.Type.CANCELLED, 1, "a");
			e.app(8102, 22, 1, "SELECTED", true); e.confirm(8102, 7102); e.change(9102, 7102, WorkChange.Type.CANCELLED, 1, "b");
			var r = e.service.close(e.employer, e.postingId, e.scheduleId, KEY, e.latest());
			assertThat(r.confirmedCount()).isZero();
			assertThat(r.notSelectedCount()).isZero();
			assertThat(e.storedClosures.get(0).getConfirmedCount()).isZero();
			assertThat(e.existing).hasSize(2).allSatisfy(c -> assertThat(c.getChangeType()).isEqualTo(WorkChange.Type.CANCELLED));
		}

		@Test
		@DisplayName("확인값 대문자는 정규화되어 일치, 요청 키 대문자는 소문자로 저장")
		void normalized() {
			var version = w.version();
			w.service.close(w.employer, w.postingId, w.scheduleId, KEY.toUpperCase(), body(version.toUpperCase()));
			assertThat(w.storedReceipts.get(0).getRequestKey()).isEqualTo(KEY);
			assertThat(w.storedReceipts.get(0).getRequestFingerprint()).isEqualTo(RecruitmentCloseInput.fingerprint(w.postingId, w.scheduleId, version));
		}

		@Test
		@DisplayName("큰 ID(Long 캐시 범위 밖): 마감·재요청·이미 CLOSED 새 요청 모두 정상")
		void largeIds() {
			var big = new RecruitmentCloseWorld(700_001L, 700_101L, 700_201L);
			big.app(900_001, 800_001, 1, "SELECTED", true); big.confirm(900_001, 910_001);
			big.app(900_002, 800_002, 1, "PENDING", true);
			var version = big.version();
			var first = big.service.close(big.employer, big.postingId, big.scheduleId, KEY, body(version));
			assertThat(first.notSelectedCount()).isEqualTo(1);
			assertThat(big.find(900_002).getRecruitmentClosureId()).isEqualTo(901L);
			var replay = big.service.close(big.employer, big.postingId, big.scheduleId, KEY, body(version));
			assertThat(replay).isEqualTo(first);
			var again = big.service.close(big.employer, big.postingId, big.scheduleId, KEY2, big.latest());
			assertThat(again.closureId()).isEqualTo(first.closureId());
			assertThat(again.closedAt()).isEqualTo(first.closedAt());
			assertThat(again.notSelectedCount()).isZero();
			assertThat(big.storedClosures).hasSize(1);
			assertThat(big.storedReceipts).hasSize(2);
		}
	}

	@Nested
	@DisplayName("거절: 상태·명단·권한·입력")
	class Rejections {
		@Test
		@DisplayName("REMOVED 새 요청은 409 RECRUITMENT_CANCELLED, 명단 잠금·저장·시각 읽기 없음")
		void removed() {
			var version = w.version();
			w.status(WorkSchedule.Status.REMOVED);
			clearInvocations(w.targets);
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version)), HttpStatus.CONFLICT, "RECRUITMENT_CANCELLED");
			verify(w.targets, never()).findCurrentForUpdate(anyLong());
			nothingWritten();
			assertThat(w.clock.reads).isZero();
		}

		@Test
		@DisplayName("명단 확인값 불일치는 409 TARGETS_CHANGED, 마감·미선정·성공 기록 없음, 시각 읽기 없음")
		void staleVersion() {
			var version = w.version();
			w.app(8006, 16, 1, "PENDING", true);
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version)), HttpStatus.CONFLICT, "TARGETS_CHANGED");
			nothingWritten();
			assertThat(w.find(8006).getStatus()).isEqualTo("PENDING");
			assertThat(w.schedule.getStatus()).isEqualTo(WorkSchedule.Status.OPEN);
			assertThat(w.clock.reads).isZero();
		}

		@Test
		@DisplayName("새 선정(대기→선정+근무)으로 명단이 바뀌면 409")
		void newSelection() {
			var version = w.version();
			ReflectionTestUtils.setField(w.find(8004), "status", "SELECTED"); w.confirm(8004, 7004);
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version)), HttpStatus.CONFLICT, "TARGETS_CHANGED");
			verify(w.closures, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("이미 CLOSED여도 오래된 확인값의 새 요청은 409")
		void staleOnClosed() {
			close(KEY);
			var old = w.version();
			w.app(8006, 16, 1, "PENDING", true);
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY2, body(old)), HttpStatus.CONFLICT, "TARGETS_CHANGED");
			assertThat(w.storedReceipts).hasSize(1);
			assertThat(w.find(8006).getStatus()).isEqualTo("PENDING");
		}

		@Test
		@DisplayName("모순 명단(SELECTED인데 근무 없음)은 409 WORK_STATE_CONFLICT, 저장 없음")
		void contradiction() {
			var version = w.version();
			ReflectionTestUtils.setField(w.find(8004), "status", "SELECTED");
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version)), HttpStatus.CONFLICT, "WORK_STATE_CONFLICT");
			verify(w.closures, never()).saveAndFlush(any());
			verify(w.receipts, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("고용주 아님·회원 없음: AccessDenied, 요청 잠금·공고 조회 전 중단")
		void role() {
			var version = w.version();
			willReturn(Optional.of(SelectionFixtures.member(w.employer, MemberRole.WORKER))).given(w.members).findById(w.employer);
			assertThatThrownBy(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version))).isInstanceOf(AccessDeniedException.class);
			willReturn(Optional.empty()).given(w.members).findById(w.employer);
			assertThatThrownBy(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version))).isInstanceOf(AccessDeniedException.class);
			verifyNoInteractions(w.requestLocks, w.postings, w.schedules, w.receipts, w.closures);
		}

		@Test
		@DisplayName("본인 공고 아님 404 JOB_POSTING_NOT_FOUND, 공고의 일정 아님 404 WORK_SCHEDULE_NOT_FOUND, 요청 잠금 행 없음 503")
		void ownership() {
			var version = w.version();
			fails(() -> w.service.close(w.employer, 102, w.scheduleId, KEY, body(version)), HttpStatus.NOT_FOUND, "JOB_POSTING_NOT_FOUND");
			fails(() -> w.service.close(w.employer, w.postingId, 202, KEY, body(version)), HttpStatus.NOT_FOUND, "WORK_SCHEDULE_NOT_FOUND");
			willReturn(Optional.empty()).given(w.requestLocks).lockEmployer(w.employer);
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version)), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			verify(w.receipts, never()).findByEmployerIdAndRequestKey(anyLong(), any());
			nothingWritten();
		}

		@Test
		@DisplayName("잘못된 키·확인값·ID는 400, 회원·잠금 조회 전 중단")
		void input() {
			var hex = "a".repeat(64);
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, "not-a-uuid", body(hex)), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, null, body(hex)), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body("abc")), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, null), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			fails(() -> w.service.close(0, w.postingId, w.scheduleId, KEY, body(hex)), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			fails(() -> w.service.close(w.employer, 0, w.scheduleId, KEY, body(hex)), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			verifyNoInteractions(w.members, w.requestLocks, w.postings, w.schedules, w.receipts, w.closures, w.targets);
		}
	}

	@Nested
	@DisplayName("이미 CLOSED의 새 요청")
	class AlreadyClosed {
		@Test
		@DisplayName("최신 확인 후 새 키: 200·미선정 0·기존 이력 ID·최초 시각 반환, 성공 기록만 추가·이력 추가 없음")
		void newKey() {
			var first = close(KEY);
			w.clock.now = Instant.parse("2026-12-06T00:00:00Z");
			var second = close(KEY2);
			assertThat(second.recruitmentStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
			assertThat(second.closureId()).isEqualTo(first.closureId());
			assertThat(second.closedAt()).isEqualTo(first.closedAt());
			assertThat(second.confirmedCount()).isEqualTo(2);
			assertThat(second.notSelectedCount()).isZero();
			assertThat(w.storedClosures).hasSize(1);
			assertThat(w.storedReceipts).hasSize(2);
			assertThat(w.storedReceipts.get(1).getClosureId()).isEqualTo(first.closureId());
			assertThat(w.storedReceipts.get(1).getCreatedAtUtc()).isEqualTo(LocalDateTime.parse("2026-12-06T00:00:00"));
			assertThat(w.find(8004).getRecruitmentClosureId()).isEqualTo(first.closureId());
		}

		@Test
		@DisplayName("일반 마감 연결 없는 기존 CLOSED: closureId·closedAt null, 미선정 0, 대기 지원 그대로, 이력 미생성")
		void legacyClosed() {
			w.status(WorkSchedule.Status.CLOSED);
			var r = close(KEY);
			assertThat(r.closureId()).isNull();
			assertThat(r.closedAt()).isNull();
			assertThat(r.notSelectedCount()).isZero();
			assertThat(r.confirmedCount()).isEqualTo(2);
			assertThat(w.find(8004).getStatus()).isEqualTo("PENDING");
			verify(w.closures, never()).saveAndFlush(any());
			assertThat(w.storedReceipts).hasSize(1);
			assertThat(w.storedReceipts.get(0).getClosureId()).isNull();
			assertThat(w.codec.decode(w.storedReceipts.get(0).getResponsePayload())).isEqualTo(r);
		}

		@Test
		@DisplayName("현재 마감 연결이 없는 이력·다른 일정·다른 고용주의 이력을 가리키면 503, 성공 기록 없음")
		void brokenLink() {
			w.status(WorkSchedule.Status.CLOSED);
			ReflectionTestUtils.setField(w.schedule, "recruitmentClosureId", 999L);
			fails(() -> close(KEY), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			var foreign = new RecruitmentClosure(w.employer, w.postingId, 202, WorkSchedule.Status.OPEN, NOW_UTC, 0, 0);
			ReflectionTestUtils.setField(foreign, "id", 950L);
			w.storedClosures.add(foreign);
			ReflectionTestUtils.setField(w.schedule, "recruitmentClosureId", 950L);
			fails(() -> close(KEY), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			var otherEmployer = new RecruitmentClosure(77, w.postingId, w.scheduleId, WorkSchedule.Status.OPEN, NOW_UTC, 0, 0);
			ReflectionTestUtils.setField(otherEmployer, "id", 951L);
			w.storedClosures.add(otherEmployer);
			ReflectionTestUtils.setField(w.schedule, "recruitmentClosureId", 951L);
			fails(() -> close(KEY), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			verify(w.receipts, never()).saveAndFlush(any());
		}
	}

	@Nested
	@DisplayName("성공 요청 재전송")
	class Replay {
		private String version;
		private RecruitmentCloseResponse first;

		@BeforeEach
		void first() {
			version = w.version();
			first = w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version));
			clearInvocations(w.targets, w.closures, w.receipts);
		}
		private RecruitmentCloseResponse replay() { return w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version)); }
		private void noNewWork() {
			assertThat(w.storedClosures).hasSize(1);
			assertThat(w.storedReceipts).hasSize(1);
			assertThat(w.clock.reads).isEqualTo(1);
			verify(w.targets, never()).findCurrentForUpdate(anyLong());
			verify(w.closures, never()).saveAndFlush(any());
			verify(w.receipts, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("같은 키·본문: 최초 응답 200 그대로, 시각·명단·이력·성공 기록 추가 없음")
		void same() {
			w.clock.now = Instant.parse("2026-12-09T00:00:00Z");
			assertThat(replay()).isEqualTo(first);
			noNewWork();
		}

		@Test
		@DisplayName("대문자 키·대문자 확인값도 정규화 후 같은 요청")
		void normalizedReplay() {
			assertThat(w.service.close(w.employer, w.postingId, w.scheduleId, KEY.toUpperCase(), body(version.toUpperCase()))).isEqualTo(first);
			noNewWork();
		}

		@Test
		@DisplayName("성공 후 명단 변경·REMOVED·재개(OPEN·연결 해제·새 대기자) 가정에서도 최초 결과만 반환, 다시 닫지 않음")
		void afterStateChanges() {
			w.app(8006, 16, 1, "PENDING", true);
			assertThat(replay()).isEqualTo(first);
			w.status(WorkSchedule.Status.REMOVED);
			assertThat(replay()).isEqualTo(first);
			w.status(WorkSchedule.Status.OPEN);
			ReflectionTestUtils.setField(w.schedule, "recruitmentClosureId", null);
			assertThat(replay()).isEqualTo(first);
			assertThat(w.schedule.getStatus()).isEqualTo(WorkSchedule.Status.OPEN);
			assertThat(w.schedule.getRecruitmentClosureId()).isNull();
			assertThat(w.find(8006).getStatus()).isEqualTo("PENDING");
			noNewWork();
		}

		@Test
		@DisplayName("재개 가정 후 새 키·최신 확인값의 실제 마감은 새 이력, 이전 이력·지원 연결 보존")
		void reopenThenCloseAgain() {
			w.status(WorkSchedule.Status.OPEN);
			ReflectionTestUtils.setField(w.schedule, "recruitmentClosureId", null);
			w.app(8006, 16, 1, "PENDING", true);
			w.clock.now = Instant.parse("2026-12-07T00:00:00.000001Z");
			var again = close(KEY2);
			assertThat(again.closureId()).isEqualTo(902L);
			assertThat(again.notSelectedCount()).isEqualTo(1);
			assertThat(w.storedClosures).hasSize(2);
			assertThat(w.storedClosures.get(0).getClosedAtUtc()).isEqualTo(NOW_UTC);
			assertThat(w.find(8004).getRecruitmentClosureId()).isEqualTo(901L);
			assertThat(w.find(8006).getRecruitmentClosureId()).isEqualTo(902L);
			assertThat(w.schedule.getRecruitmentClosureId()).isEqualTo(902L);
			assertThat(replay()).isEqualTo(first);
		}

		@Test
		@DisplayName("같은 키에 최신 확인값·다른 일정·다른 공고를 보내면 409 IDEMPOTENCY_KEY_CONFLICT")
		void conflict() {
			var latest = w.version();
			assertThat(latest).isNotEqualTo(version);
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(latest)), HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT");
			var other = new RecruitmentCloseReceipt(w.employer, KEY2, w.postingId, 202, 901L,
				RecruitmentCloseInput.fingerprint(w.postingId, w.scheduleId, version), w.storedReceipts.get(0).getResponsePayload(), NOW_UTC);
			w.storedReceipts.add(other);
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY2, body(version)), HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT");
			var otherPosting = new RecruitmentCloseReceipt(w.employer, "11111111-1111-4111-8111-111111111111", 102, w.scheduleId, 901L,
				RecruitmentCloseInput.fingerprint(w.postingId, w.scheduleId, version), w.storedReceipts.get(0).getResponsePayload(), NOW_UTC);
			w.storedReceipts.add(otherPosting);
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, "11111111-1111-4111-8111-111111111111", body(version)),
				HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_CONFLICT");
			assertThat(w.storedClosures).hasSize(1);
		}

		@Test
		@DisplayName("재전송에도 현재 DB 역할·공고 소유권 확인")
		void stillChecksRoleAndOwnership() {
			willReturn(Optional.of(SelectionFixtures.member(w.employer, MemberRole.WORKER))).given(w.members).findById(w.employer);
			assertThatThrownBy(this::replay).isInstanceOf(AccessDeniedException.class);
			willReturn(Optional.of(SelectionFixtures.member(w.employer, MemberRole.EMPLOYER))).given(w.members).findById(w.employer);
			willReturn(Optional.empty()).given(w.postings).findOwnedForUpdate(w.postingId, w.employer);
			fails(this::replay, HttpStatus.NOT_FOUND, "JOB_POSTING_NOT_FOUND");
			verify(w.receipts, never()).findByEmployerIdAndRequestKey(anyLong(), any());
		}

		@Test
		@DisplayName("다른 고용주의 같은 UUID 성공 기록과 혼동하지 않음(조회는 고용주·키 기준)")
		void otherEmployerSameKey() {
			var fresh = new RecruitmentCloseWorld().normal();
			var foreign = new RecruitmentCloseReceipt(77, KEY, 555, 666, 1L, "0".repeat(64),
				fresh.codec.encode(new RecruitmentCloseResponse(555, 666, WorkSchedule.Status.CLOSED, 1L,
					OffsetDateTime.parse("2026-01-01T00:00:00+09:00"), 9, 9)), NOW_UTC);
			fresh.storedReceipts.add(foreign);
			var r = fresh.service.close(fresh.employer, fresh.postingId, fresh.scheduleId, KEY, fresh.latest());
			assertThat(r.jobPostingId()).isEqualTo(fresh.postingId);
			assertThat(r.closureId()).isEqualTo(901L);
			verify(fresh.receipts).findByEmployerIdAndRequestKey(fresh.employer, KEY);
			assertThat(fresh.storedReceipts).hasSize(2);
		}

		@Test
		@DisplayName("성공 기록은 삭제·갱신하지 않음(삭제 호출 없음)")
		void neverDeleted() {
			replay(); replay();
			verify(w.receipts, never()).delete(any());
			verify(w.receipts, never()).deleteAll();
			verify(w.receipts, never()).deleteById(any());
			verify(w.closures, never()).delete(any());
		}
	}

	@Nested
	@DisplayName("손상되거나 범위가 맞지 않는 성공 기록")
	class CorruptReceipt {
		private String version;
		@BeforeEach
		void prepare() { version = w.version(); }

		private void stored(Long closureId, String payload) {
			w.storedReceipts.add(new RecruitmentCloseReceipt(w.employer, KEY, w.postingId, w.scheduleId, closureId,
				RecruitmentCloseInput.fingerprint(w.postingId, w.scheduleId, version), payload, NOW_UTC));
		}
		private String json(long posting, long schedule, String status, Long closureId, String closedAt, long confirmed, long notSelected) {
			return "{\"jobPostingId\":" + posting + ",\"workScheduleId\":" + schedule + ",\"recruitmentStatus\":\"" + status
				+ "\",\"closureId\":" + closureId + ",\"closedAt\":" + (closedAt == null ? "null" : "\"" + closedAt + "\"")
				+ ",\"confirmedCount\":" + confirmed + ",\"notSelectedCount\":" + notSelected + "}";
		}
		private void rejected() {
			assertThatThrownBy(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version)))
				.isInstanceOf(RuntimeException.class).isNotInstanceOf(RecruitmentCloseException.class);
			assertThat(w.storedClosures).isEmpty();
			assertThat(w.find(8004).getStatus()).isEqualTo("PENDING");
		}

		@Test @DisplayName("정상 기록은 그대로 반환(대조군)")
		void control() {
			stored(901L, json(w.postingId, w.scheduleId, "CLOSED", 901L, "2026-12-05T12:04:05.123456+09:00", 2, 1));
			var r = w.service.close(w.employer, w.postingId, w.scheduleId, KEY, body(version));
			assertThat(r.closureId()).isEqualTo(901L);
			assertThat(w.storedClosures).isEmpty();
		}
		@Test @DisplayName("JSON 손상") void broken() { stored(901L, "{not json"); rejected(); }
		@Test @DisplayName("빈 객체") void emptyObject() { stored(null, "{}"); rejected(); }
		@Test @DisplayName("다른 공고") void otherPosting() { stored(901L, json(102, w.scheduleId, "CLOSED", 901L, "2026-12-05T12:04:05+09:00", 2, 1)); rejected(); }
		@Test @DisplayName("다른 일정") void otherSchedule() { stored(901L, json(w.postingId, 202, "CLOSED", 901L, "2026-12-05T12:04:05+09:00", 2, 1)); rejected(); }
		@Test @DisplayName("CLOSED 아님") void notClosed() { stored(901L, json(w.postingId, w.scheduleId, "OPEN", 901L, "2026-12-05T12:04:05+09:00", 2, 1)); rejected(); }
		@Test @DisplayName("기록의 마감 ID와 응답 불일치") void closureMismatch() { stored(902L, json(w.postingId, w.scheduleId, "CLOSED", 901L, "2026-12-05T12:04:05+09:00", 2, 1)); rejected(); }
		@Test @DisplayName("마감 ID만 있고 시각 null") void idWithoutTime() { stored(901L, json(w.postingId, w.scheduleId, "CLOSED", 901L, null, 2, 1)); rejected(); }
		@Test @DisplayName("시각만 있고 마감 ID null") void timeWithoutId() { stored(null, json(w.postingId, w.scheduleId, "CLOSED", null, "2026-12-05T12:04:05+09:00", 2, 0)); rejected(); }
		@Test @DisplayName("마감 ID 0") void zeroId() { stored(0L, json(w.postingId, w.scheduleId, "CLOSED", 0L, "2026-12-05T12:04:05+09:00", 2, 1)); rejected(); }
		@Test @DisplayName("음수 집계") void negative() { stored(901L, json(w.postingId, w.scheduleId, "CLOSED", 901L, "2026-12-05T12:04:05+09:00", -1, 1)); rejected(); }
		@Test @DisplayName("연결 없는 CLOSED인데 미선정 1") void nullClosureWithRejections() { stored(null, json(w.postingId, w.scheduleId, "CLOSED", null, null, 2, 1)); rejected(); }
	}

	@Nested
	@DisplayName("잠금 순서·저장 예외 (mock 호출 기준)")
	class OrderAndFailures {
		@Test
		@DisplayName("역할 → 요청 잠금 → 공고 → 일정 → 성공 키 → 현재 지원 → 근무 → 변경 → 이력 → 성공 기록 순서, 시각은 잠금·명단 비교 후")
		void lockOrder() {
			var request = w.latest();
			clearInvocations(w.members, w.targets);
			int[] readsAtChanges = {-1};
			willAnswer(i -> { readsAtChanges[0] = w.clock.reads; return w.existing; }).given(w.targets).findChangesForUpdate(any());
			w.service.close(w.employer, w.postingId, w.scheduleId, KEY, request);
			var order = inOrder(w.members, w.requestLocks, w.postings, w.schedules, w.receipts, w.targets, w.closures);
			order.verify(w.members).findById(w.employer);
			order.verify(w.requestLocks).ensureExists(w.employer);
			order.verify(w.requestLocks).lockEmployer(w.employer);
			order.verify(w.postings).findOwnedForUpdate(w.postingId, w.employer);
			order.verify(w.schedules).findByIdAndJobPosting_Id(w.scheduleId, w.postingId);
			order.verify(w.receipts).findByEmployerIdAndRequestKey(w.employer, KEY);
			order.verify(w.targets).findCurrentForUpdate(w.scheduleId);
			order.verify(w.targets).findAssignmentsForUpdate(java.util.List.of(8001L, 8002L, 8003L, 8004L, 8005L));
			order.verify(w.targets).findChangesForUpdate(java.util.List.of(7001L, 7002L, 7003L));
			order.verify(w.closures).saveAndFlush(any());
			order.verify(w.receipts).saveAndFlush(any());
			assertThat(readsAtChanges[0]).isZero();
			assertThat(w.clock.reads).isEqualTo(1);
			verify(w.targets, never()).findCurrent(anyLong());
			verify(w.targets, never()).findAssignments(any());
			verify(w.targets, never()).findChanges(any());
		}

		@Test
		@DisplayName("서비스는 보험 스트림·개인 변경·버전 저장소를 의존하지 않음(생성자 매개변수)")
		void noInsuranceDependencies() {
			var types = Arrays.stream(RecruitmentCloseService.class.getConstructors()[0].getParameterTypes()).map(Class::getSimpleName).toList();
			assertThat(types).containsExactly("MemberRepository", "JobPostingRepository", "WorkScheduleRepository",
				"RecruitmentCloseTargetsRepository", "RecruitmentCloseRequestLockRepository", "RecruitmentClosureRepository",
				"RecruitmentCloseReceiptRepository", "RecruitmentCloseCodec", "Clock");
		}

		@Test
		@DisplayName("이력 저장 실패: 예외 전파, 대기자·일정·성공 기록 변경 없음")
		void closureSaveFails() {
			var request = w.latest();
			willThrow(new DataIntegrityViolationException("dup")).given(w.closures).saveAndFlush(any());
			assertThatThrownBy(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, request)).isInstanceOf(DataIntegrityViolationException.class);
			assertThat(w.find(8004).getStatus()).isEqualTo("PENDING");
			assertThat(w.schedule.getStatus()).isEqualTo(WorkSchedule.Status.OPEN);
			verify(w.receipts, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("이력 저장 후 ID 없음: 503, 지원·일정·성공 기록 변경 없음")
		void closureWithoutId() {
			var request = w.latest();
			willAnswer(i -> i.getArgument(0)).given(w.closures).saveAndFlush(any());
			fails(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, request), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			assertThat(w.find(8004).getStatus()).isEqualTo("PENDING");
			assertThat(w.schedule.getStatus()).isEqualTo(WorkSchedule.Status.OPEN);
			verify(w.receipts, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("성공 기록 저장 실패: 예외 전파(성공 응답으로 바꾸지 않음). 메모리 변경의 실제 롤백은 미검증")
		void receiptSaveFails() {
			var request = w.latest();
			willThrow(new QueryTimeoutException("timeout")).given(w.receipts).saveAndFlush(any());
			assertThatThrownBy(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, request)).isInstanceOf(QueryTimeoutException.class);
			assertThat(w.storedReceipts).isEmpty();
		}

		@Test
		@DisplayName("명단 잠금 조회 실패: 예외 전파, 이력·성공 기록 없음")
		void lockReadFails() {
			var request = w.latest();
			willThrow(new QueryTimeoutException("lock wait")).given(w.targets).findCurrentForUpdate(anyLong());
			assertThatThrownBy(() -> w.service.close(w.employer, w.postingId, w.scheduleId, KEY, request)).isInstanceOf(QueryTimeoutException.class);
			nothingWritten();
		}
	}
}
