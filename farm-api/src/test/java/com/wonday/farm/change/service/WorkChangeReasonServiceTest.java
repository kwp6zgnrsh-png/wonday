package com.wonday.farm.change.service;

import static com.wonday.farm.insurance.testsupport.InsuranceFixtures.assignment;
import static com.wonday.farm.insurance.testsupport.InsuranceFixtures.change;
import static com.wonday.farm.insurance.testsupport.InsuranceFixtures.member;
import static com.wonday.farm.insurance.testsupport.InsuranceFixtures.memberWithRoleCode;
import static com.wonday.farm.insurance.testsupport.InsuranceFixtures.stream;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.change.dto.WorkChangeReasonRequest;
import com.wonday.farm.change.dto.WorkChangeResultResponse;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.entity.WorkChange.Reason;
import com.wonday.farm.change.entity.WorkChange.Type;
import com.wonday.farm.change.entity.WorkChange.WeatherReason;
import com.wonday.farm.change.exception.WorkChangeReasonException;
import com.wonday.farm.change.repository.WorkChangeRepository;
import com.wonday.farm.insurance.entity.ChangeStream;
import com.wonday.farm.insurance.entity.WorkChangeVersion;
import com.wonday.farm.insurance.exception.InsuranceApiException;
import com.wonday.farm.insurance.repository.ChangeStreamRepository;
import com.wonday.farm.insurance.repository.WorkChangeVersionRepository;
import com.wonday.farm.insurance.testsupport.InsuranceFixtures;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.repository.WorkAssignmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 실제 WorkChangeReasonService. Repository는 mock, Clock은 테스트가 제어한다. 직접 생성했으므로 Spring 트랜잭션 프록시를 거치지 않는다.
// 호출 순서·인자·예외 전파는 확인하지만 실제 MySQL 행 잠금·대기·REPEATABLE READ 스냅샷·롤백·유니크 제약은 증명하지 않는다.
// 예외 후 메모리 엔티티가 되돌아가는지는 기대하지 않는다(실제 롤백은 DB·영속성 컨텍스트의 몫).
@DisplayName("CHANGE-04 변경 결과 조회·사유 보완 서비스 (WorkChangeReasonService)")
class WorkChangeReasonServiceTest {
	private static final long EMPLOYER = 10L, WORKER = 5L, OTHER = 99L, ASSIGNMENT = 31L, CHANGE_ID = 77L;
	private static final LocalDateTime EFFECTIVE = LocalDateTime.parse("2026-11-29T22:00:00.123456"); // 07:00:00.123456 GMT+9
	private static final LocalDateTime RECORDED = LocalDateTime.parse("2026-11-29T22:00:01.000001");
	private static final LocalDateTime UPDATED = LocalDateTime.parse("2026-11-29T22:20:00");
	private static final Instant NOW = Instant.parse("2026-12-05T03:04:05.123456789Z");
	private static final LocalDateTime NOW_UTC = LocalDateTime.parse("2026-12-05T03:04:05.123456");

	private final MemberRepository members = mock(MemberRepository.class);
	private final WorkAssignmentRepository assignments = mock(WorkAssignmentRepository.class);
	private final WorkChangeRepository changes = mock(WorkChangeRepository.class);
	private final ChangeStreamRepository streams = mock(ChangeStreamRepository.class);
	private final WorkChangeVersionRepository versions = mock(WorkChangeVersionRepository.class);
	private final MutableClock clock = new MutableClock(NOW);
	private final WorkChangeReasonService service = new WorkChangeReasonService(members, assignments, changes, streams, versions, clock);
	private WorkAssignment stored;
	private WorkChange current;
	private ChangeStream stream;
	private final List<WorkChangeVersion> saved = new ArrayList<>();

	static final class MutableClock extends Clock {
		Instant now;
		int reads;
		MutableClock(Instant now) { this.now = now; }
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId zone) { return this; }
		@Override public Instant instant() { reads++; return now; }
	}

	private static WorkAssignmentRepository.Ownership ownership(long workerId, long employerId) {
		return new WorkAssignmentRepository.Ownership() {
			public long getWorkerId() { return workerId; }
			public long getEmployerId() { return employerId; }
		};
	}
	private static WorkChange stored(Type type, Reason reason, WeatherReason weather, String detail, long version) {
		var change = change(CHANGE_ID, ASSIGNMENT, type, reason, weather, detail, EFFECTIVE, RECORDED);
		ReflectionTestUtils.setField(change, "updatedAt", UPDATED);
		ReflectionTestUtils.setField(change, "sourceVersion", version);
		return change;
	}
	private static WorkChangeReasonRequest body(String version, String reason, String weather, String detail) {
		return new WorkChangeReasonRequest(version, reason, weather, detail);
	}
	private static void expect(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, HttpStatus status, String code) {
		var thrown = catchThrowable(call);
		assertThat(thrown).isNotNull();
		if (thrown instanceof WorkChangeReasonException e) {
			assertThat(e.status()).isEqualTo(status);
			assertThat(e.code()).isEqualTo(code);
		} else if (thrown instanceof InsuranceApiException e) {
			assertThat(e.status()).isEqualTo(status);
			assertThat(e.code()).isEqualTo(code);
		} else {
			throw new AssertionError("예상하지 못한 예외", thrown);
		}
	}

	@BeforeEach
	void owned() {
		given(members.findById(EMPLOYER)).willReturn(Optional.of(member(EMPLOYER, MemberRole.EMPLOYER)));
		given(members.findById(WORKER)).willReturn(Optional.of(member(WORKER, MemberRole.WORKER)));
		given(assignments.findOwnership(ASSIGNMENT)).willReturn(Optional.of(ownership(WORKER, EMPLOYER)));
		stored = assignment(ASSIGNMENT);
		given(assignments.findById(ASSIGNMENT)).willReturn(Optional.of(stored));
		given(assignments.findByIdForUpdate(ASSIGNMENT)).willReturn(Optional.of(stored));
		current = stored(Type.CANCELLED, Reason.WEATHER, WeatherReason.RAIN, "강수로 작업 취소", 3);
		given(changes.findByAssignmentId(ASSIGNMENT)).willReturn(Optional.of(current));
		given(changes.findForUpdate(ASSIGNMENT)).willReturn(Optional.of(current));
		stream = stream(WORKER, 40);
		given(streams.lockWorker(WORKER)).willReturn(Optional.of(stream));
		given(versions.saveAndFlush(any())).willAnswer(invocation -> {
			WorkChangeVersion version = invocation.getArgument(0);
			saved.add(version);
			return version;
		});
	}

	private void assertNoWrites() {
		verify(versions, never()).saveAndFlush(any());
		verify(versions, never()).save(any());
		verify(changes, never()).save(any());
		verify(changes, never()).saveAndFlush(any());
		assertThat(clock.reads).isZero();
	}

	@Nested
	@DisplayName("조회 GET")
	class Find {
		@Test
		@DisplayName("고용주 본인 공고: 확정 약정 복사본·최신 원본·+09:00 변환·문자열 버전")
		void employerOwn() {
			var result = service.find(EMPLOYER, ASSIGNMENT);
			assertThat(result).isEqualTo(new WorkChangeResultResponse(ASSIGNMENT, "GMT+9",
				OffsetDateTime.parse("2026-11-30T08:00+09:00"), OffsetDateTime.parse("2026-11-30T17:00+09:00"),
				OffsetDateTime.parse("2026-11-30T12:00+09:00"), OffsetDateTime.parse("2026-11-30T13:00+09:00"),
				CHANGE_ID, Type.CANCELLED, Reason.WEATHER, WeatherReason.RAIN, "강수로 작업 취소",
				OffsetDateTime.parse("2026-11-30T07:00:00.123456+09:00"), OffsetDateTime.parse("2026-11-30T07:00:01.000001+09:00"),
				OffsetDateTime.parse("2026-11-30T07:20+09:00"), "3"));
			assertThat(result.effectiveAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		}

		@Test
		@DisplayName("근로자 본인 근무: 같은 결과")
		void workerOwn() {
			assertThat(service.find(WORKER, ASSIGNMENT)).isEqualTo(service.find(EMPLOYER, ASSIGNMENT));
		}

		@Test
		@DisplayName("타인 공고·타인 근무·없는 근무는 같은 404 WORK_ASSIGNMENT_NOT_FOUND, 약정·변경 미조회")
		void othersAreNotFound() {
			given(members.findById(OTHER)).willReturn(Optional.of(member(OTHER, MemberRole.EMPLOYER)));
			expect(() -> service.find(OTHER, ASSIGNMENT), HttpStatus.NOT_FOUND, "WORK_ASSIGNMENT_NOT_FOUND");
			given(members.findById(OTHER)).willReturn(Optional.of(member(OTHER, MemberRole.WORKER)));
			expect(() -> service.find(OTHER, ASSIGNMENT), HttpStatus.NOT_FOUND, "WORK_ASSIGNMENT_NOT_FOUND");
			given(assignments.findOwnership(ASSIGNMENT)).willReturn(Optional.empty());
			expect(() -> service.find(EMPLOYER, ASSIGNMENT), HttpStatus.NOT_FOUND, "WORK_ASSIGNMENT_NOT_FOUND");
			verify(assignments, never()).findById(anyLong());
			verify(changes, never()).findByAssignmentId(anyLong());
		}

		@Test
		@DisplayName("역할은 DB 값 기준: DB상 근로자인 공고 고용주 ID·DB상 고용주인 근무자 ID는 404")
		void roleFromDatabase() {
			// 공고 고용주 ID가 10이지만 DB 역할이 WORKER면 근로자 범위로 판단한다.
			given(members.findById(EMPLOYER)).willReturn(Optional.of(member(EMPLOYER, MemberRole.WORKER)));
			expect(() -> service.find(EMPLOYER, ASSIGNMENT), HttpStatus.NOT_FOUND, "WORK_ASSIGNMENT_NOT_FOUND");
			given(members.findById(WORKER)).willReturn(Optional.of(member(WORKER, MemberRole.EMPLOYER)));
			expect(() -> service.find(WORKER, ASSIGNMENT), HttpStatus.NOT_FOUND, "WORK_ASSIGNMENT_NOT_FOUND");
		}

		@Test
		@DisplayName("회원 없음·알 수 없는 역할 코드는 AccessDenied(403), 근무 조회 전")
		void unknownRole() {
			given(members.findById(EMPLOYER)).willReturn(Optional.empty());
			assertThatThrownBy(() -> service.find(EMPLOYER, ASSIGNMENT)).isInstanceOf(AccessDeniedException.class);
			given(members.findById(EMPLOYER)).willReturn(Optional.of(memberWithRoleCode(EMPLOYER, "ADMIN")));
			assertThatThrownBy(() -> service.find(EMPLOYER, ASSIGNMENT)).isInstanceOf(AccessDeniedException.class);
			verifyNoInteractions(assignments, changes, streams, versions);
		}

		@Test
		@DisplayName("소유권 통과 뒤 근무 행 없음은 404 근무, 변경 없음은 404 WORK_CHANGE_NOT_FOUND")
		void missingAssignmentOrChange() {
			given(assignments.findById(ASSIGNMENT)).willReturn(Optional.empty());
			expect(() -> service.find(EMPLOYER, ASSIGNMENT), HttpStatus.NOT_FOUND, "WORK_ASSIGNMENT_NOT_FOUND");
			given(assignments.findById(ASSIGNMENT)).willReturn(Optional.of(stored));
			given(changes.findByAssignmentId(ASSIGNMENT)).willReturn(Optional.empty());
			expect(() -> service.find(EMPLOYER, ASSIGNMENT), HttpStatus.NOT_FOUND, "WORK_CHANGE_NOT_FOUND");
			expect(() -> service.find(WORKER, ASSIGNMENT), HttpStatus.NOT_FOUND, "WORK_CHANGE_NOT_FOUND");
			verifyNoInteractions(streams, versions);
			assertNoWrites();
		}

		@Test
		@DisplayName("조회는 잠금·쓰기·Clock·버전·발행 순번을 건드리지 않음")
		void readOnly() {
			service.find(EMPLOYER, ASSIGNMENT);
			service.find(WORKER, ASSIGNMENT);
			verifyNoInteractions(streams, versions);
			verify(assignments, never()).findByIdForUpdate(anyLong());
			verify(changes, never()).findForUpdate(anyLong());
			assertNoWrites();
			assertThat(current.getSourceVersion()).isEqualTo(3);
			assertThat(current.getUpdatedAt()).isEqualTo(UPDATED);
			assertThat(stream.getLastSequence()).isEqualTo(40);
		}

		@Test
		@DisplayName("휴게 없음은 두 휴게 시각 모두 null")
		void noBreak() {
			ReflectionTestUtils.setField(stored, "agreedBreakStartAt", null);
			ReflectionTestUtils.setField(stored, "agreedBreakEndAt", null);
			var result = service.find(EMPLOYER, ASSIGNMENT);
			assertThat(result.agreedBreakStartAt()).isNull();
			assertThat(result.agreedBreakEndAt()).isNull();
		}

		@Test
		@DisplayName("현재 공고가 아닌 확정 당시 약정: 약정 복사본의 값만 응답")
		void agreedCopy() {
			ReflectionTestUtils.setField(stored, "agreedStartAt", LocalDateTime.parse("2026-11-30T06:30"));
			ReflectionTestUtils.setField(stored, "agreedEndAt", LocalDateTime.parse("2026-11-30T15:45:00.000001"));
			var result = service.find(EMPLOYER, ASSIGNMENT);
			assertThat(result.agreedStartAt()).isEqualTo(OffsetDateTime.parse("2026-11-30T06:30+09:00"));
			assertThat(result.agreedEndAt()).isEqualTo(OffsetDateTime.parse("2026-11-30T15:45:00.000001+09:00"));
		}

		@ParameterizedTest
		@ValueSource(strings = {"breakStartOnly", "breakEndOnly", "zoneNull", "zoneBlank", "zoneInvalid", "startNull", "endNull",
			"endEqualsStart", "endBeforeStart", "dstGap", "versionZero", "effectiveNull", "recordedNull", "updatedNull"})
		@DisplayName("누락·해석 불가 약정·변경 값은 임의 보완 없이 503")
		void brokenDataIs503(String broken) {
			switch (broken) {
				case "breakStartOnly" -> ReflectionTestUtils.setField(stored, "agreedBreakEndAt", null);
				case "breakEndOnly" -> ReflectionTestUtils.setField(stored, "agreedBreakStartAt", null);
				case "zoneNull" -> ReflectionTestUtils.setField(stored, "agreedTimeZone", null);
				case "zoneBlank" -> ReflectionTestUtils.setField(stored, "agreedTimeZone", " ");
				case "zoneInvalid" -> ReflectionTestUtils.setField(stored, "agreedTimeZone", "Mars/Base");
				case "startNull" -> ReflectionTestUtils.setField(stored, "agreedStartAt", null);
				case "endNull" -> ReflectionTestUtils.setField(stored, "agreedEndAt", null);
				case "endEqualsStart" -> ReflectionTestUtils.setField(stored, "agreedEndAt", LocalDateTime.parse("2026-11-30T08:00"));
				case "endBeforeStart" -> ReflectionTestUtils.setField(stored, "agreedEndAt", LocalDateTime.parse("2026-11-30T07:59:59.999999"));
				case "dstGap" -> {
					ReflectionTestUtils.setField(stored, "agreedTimeZone", "America/New_York");
					ReflectionTestUtils.setField(stored, "agreedStartAt", LocalDateTime.parse("2026-03-08T02:30"));
					ReflectionTestUtils.setField(stored, "agreedEndAt", LocalDateTime.parse("2026-03-08T10:00"));
					ReflectionTestUtils.setField(stored, "agreedBreakStartAt", null);
					ReflectionTestUtils.setField(stored, "agreedBreakEndAt", null);
				}
				case "versionZero" -> ReflectionTestUtils.setField(current, "sourceVersion", 0L);
				case "effectiveNull" -> ReflectionTestUtils.setField(current, "effectiveAt", null);
				case "recordedNull" -> ReflectionTestUtils.setField(current, "recordedAt", null);
				case "updatedNull" -> ReflectionTestUtils.setField(current, "updatedAt", null);
				default -> throw new IllegalArgumentException(broken);
			}
			expect(() -> service.find(EMPLOYER, ASSIGNMENT), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			assertNoWrites();
		}

		@Test
		@DisplayName("0·음수 회원/근무 ID는 400, 저장소 미호출")
		void invalidIds() {
			for (long[] ids : new long[][] {{0, ASSIGNMENT}, {-1, ASSIGNMENT}, {EMPLOYER, 0}, {EMPLOYER, -5}}) {
				expect(() -> service.find(ids[0], ids[1]), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			}
			verifyNoInteractions(members, assignments, changes, streams, versions);
		}
	}

	@Nested
	@DisplayName("사유 보완 PUT")
	class Update {
		private final WorkChangeReasonRequest wind = body("3", "WEATHER", "WIND", "현장 확인 결과 강풍으로 작업 취소");

		@Test
		@DisplayName("실제 변경: 잠금 순서(스트림 → 근무 → 변경) 뒤 Clock 1회·revise·새 불변 버전 저장")
		void revises() {
			var mockClock = mock(Clock.class);
			given(mockClock.instant()).willReturn(NOW);
			var local = new WorkChangeReasonService(members, assignments, changes, streams, versions, mockClock);
			var result = local.update(EMPLOYER, ASSIGNMENT, wind);

			var order = inOrder(members, assignments, streams, changes, mockClock, versions);
			order.verify(members).findById(EMPLOYER);
			order.verify(assignments).findOwnership(ASSIGNMENT);
			order.verify(streams).ensureExists(WORKER);
			order.verify(streams).lockWorker(WORKER);
			order.verify(assignments).findByIdForUpdate(ASSIGNMENT);
			order.verify(changes).findForUpdate(ASSIGNMENT);
			order.verify(mockClock).instant();
			order.verify(versions).saveAndFlush(any());
			verify(mockClock, times(1)).instant();
			verify(assignments, never()).findById(anyLong());
			verify(changes, never()).findByAssignmentId(anyLong());
			verify(changes, never()).save(any());
			verify(changes, never()).saveAndFlush(any());

			assertThat(result.sourceVersion()).isEqualTo("4");
			assertThat(result.weatherReasonCode()).isEqualTo(WeatherReason.WIND);
			assertThat(result.reasonDetail()).isEqualTo("현장 확인 결과 강풍으로 작업 취소");
			assertThat(result.updatedAt()).isEqualTo(OffsetDateTime.parse("2026-12-05T12:04:05.123456+09:00"));
			// 보존: ID·유형·발생·최초 기록·약정
			assertThat(result.changeId()).isEqualTo(CHANGE_ID);
			assertThat(result.assignmentId()).isEqualTo(ASSIGNMENT);
			assertThat(result.changeType()).isEqualTo(Type.CANCELLED);
			assertThat(result.effectiveAt()).isEqualTo(OffsetDateTime.parse("2026-11-30T07:00:00.123456+09:00"));
			assertThat(result.recordedAt()).isEqualTo(OffsetDateTime.parse("2026-11-30T07:00:01.000001+09:00"));
			assertThat(result.agreedStartAt()).isEqualTo(OffsetDateTime.parse("2026-11-30T08:00+09:00"));
			assertThat(result.agreedBreakEndAt()).isEqualTo(OffsetDateTime.parse("2026-11-30T13:00+09:00"));
			assertThat(current.getId()).isEqualTo(CHANGE_ID);
			assertThat(current.getEffectiveAt()).isEqualTo(EFFECTIVE);
			assertThat(current.getRecordedAt()).isEqualTo(RECORDED);
			assertThat(current.getUpdatedAt()).isEqualTo(NOW_UTC);
			assertThat(current.getActorId()).isEqualTo(10L);
		}

		@Test
		@DisplayName("새 버전: changeId·sourceVersion·사유·시간대·최초 시각·발행 순번(마지막+1)")
		void newVersionValues() {
			service.update(EMPLOYER, ASSIGNMENT, wind);
			assertThat(saved).hasSize(1);
			var version = saved.get(0);
			assertThat(version.getId()).isNull();
			assertThat(version.getWorkerId()).isEqualTo(WORKER);
			assertThat(version.getSequenceNo()).isEqualTo(41);
			assertThat(stream.getLastSequence()).isEqualTo(41);
			assertThat(version.getChangeId()).isEqualTo(CHANGE_ID);
			assertThat(version.getSourceVersion()).isEqualTo(4);
			assertThat(version.getAssignmentId()).isEqualTo(ASSIGNMENT);
			assertThat(version.getChangeType()).isEqualTo(Type.CANCELLED);
			assertThat(version.getReasonCode()).isEqualTo(Reason.WEATHER);
			assertThat(version.getWeatherReasonCode()).isEqualTo(WeatherReason.WIND);
			assertThat(version.getReasonDetail()).isEqualTo("현장 확인 결과 강풍으로 작업 취소");
			assertThat(version.getEventTimeZone()).isEqualTo("GMT+9");
			assertThat(version.getEffectiveAt()).isEqualTo(EFFECTIVE);
			assertThat(version.getRecordedAt()).isEqualTo(RECORDED);
			assertThat(version.getUpdatedAt()).isEqualTo(NOW_UTC);
		}

		@Test
		@DisplayName("이전 버전 객체는 원본 수정 뒤에도 값 유지, 다음 보완도 별도 객체")
		void previousVersionsUntouched() {
			var v3 = InsuranceFixtures.version(WORKER, 40, current);
			service.update(EMPLOYER, ASSIGNMENT, wind);
			clock.now = NOW.plusSeconds(60);
			service.update(EMPLOYER, ASSIGNMENT, body("4", "FARM_CIRCUMSTANCES", null, "농장 사정"));
			assertThat(v3.getSourceVersion()).isEqualTo(3);
			assertThat(v3.getWeatherReasonCode()).isEqualTo(WeatherReason.RAIN);
			assertThat(v3.getReasonDetail()).isEqualTo("강수로 작업 취소");
			assertThat(v3.getUpdatedAt()).isEqualTo(UPDATED);
			assertThat(saved).hasSize(2);
			assertThat(saved.get(0)).isNotSameAs(saved.get(1));
			assertThat(saved.get(0).getSourceVersion()).isEqualTo(4);
			assertThat(saved.get(0).getReasonCode()).isEqualTo(Reason.WEATHER);
			assertThat(saved.get(0).getWeatherReasonCode()).isEqualTo(WeatherReason.WIND);
			assertThat(saved.get(0).getUpdatedAt()).isEqualTo(NOW_UTC);
			assertThat(saved.get(0).getSequenceNo()).isEqualTo(41);
			assertThat(saved.get(1).getSourceVersion()).isEqualTo(5);
			assertThat(saved.get(1).getReasonCode()).isEqualTo(Reason.FARM_CIRCUMSTANCES);
			assertThat(saved.get(1).getWeatherReasonCode()).isNull();
			assertThat(saved.get(1).getSequenceNo()).isEqualTo(42);
			verify(versions, never()).delete(any());
			verify(versions, never()).deleteAll();
		}

		@Test
		@DisplayName("서버 시각은 마이크로초로 절삭해 UTC로 기록")
		void truncatesToMicros() {
			clock.now = Instant.parse("2026-12-05T03:04:05.999999999Z");
			service.update(EMPLOYER, ASSIGNMENT, wind);
			assertThat(current.getUpdatedAt()).isEqualTo(LocalDateTime.parse("2026-12-05T03:04:05.999999"));
		}

		@Test
		@DisplayName("오래된 버전은 같은 본문이어도 409, 미래 버전도 409 (내용 비교보다 먼저)")
		void staleVersionConflicts() {
			var same = body("2", "WEATHER", "RAIN", "강수로 작업 취소");
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, same), HttpStatus.CONFLICT, "WORK_CHANGE_VERSION_CONFLICT");
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, body("4", "WEATHER", "RAIN", "강수로 작업 취소")),
				HttpStatus.CONFLICT, "WORK_CHANGE_VERSION_CONFLICT");
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, body("1", "OTHER", null, "다른 내용")),
				HttpStatus.CONFLICT, "WORK_CHANGE_VERSION_CONFLICT");
			// 잠금은 거친 뒤 비교한다.
			verify(changes, times(3)).findForUpdate(ASSIGNMENT);
			assertNoWrites();
			assertThat(current.getSourceVersion()).isEqualTo(3);
			assertThat(stream.getLastSequence()).isEqualTo(40);
		}

		@Test
		@DisplayName("최신 버전 + 정규화 후 같은 내용은 200 현재 결과, Clock·revise·버전 저장·순번 증가 없음 (잠금 조회는 수행)")
		void sameContent() {
			var result = service.update(EMPLOYER, ASSIGNMENT, body("3", "WEATHER", "RAIN", " 　강수로 작업 취소\n "));
			assertThat(result.sourceVersion()).isEqualTo("3");
			assertThat(result.updatedAt()).isEqualTo(OffsetDateTime.parse("2026-11-30T07:20+09:00"));
			assertThat(result.reasonDetail()).isEqualTo("강수로 작업 취소");
			assertNoWrites();
			assertThat(current.getSourceVersion()).isEqualTo(3);
			assertThat(current.getUpdatedAt()).isEqualTo(UPDATED);
			assertThat(stream.getLastSequence()).isEqualTo(40);
			verify(streams).ensureExists(WORKER);
			verify(streams).lockWorker(WORKER);
			verify(changes).findForUpdate(ASSIGNMENT);
		}

		@Test
		@DisplayName("같은 내용 판정: 저장값 앞뒤 공백·설명 null과 생략도 정규화 비교")
		void sameContentNormalization() {
			ReflectionTestUtils.setField(current, "reasonDetail", "  강수로 작업 취소\t");
			assertThat(service.update(EMPLOYER, ASSIGNMENT, body("3", "WEATHER", "RAIN", "강수로 작업 취소")).sourceVersion()).isEqualTo("3");
			ReflectionTestUtils.setField(current, "reasonDetail", null);
			assertThat(service.update(EMPLOYER, ASSIGNMENT, body("3", "WEATHER", "RAIN", null)).sourceVersion()).isEqualTo("3");
			assertThat(service.update(EMPLOYER, ASSIGNMENT, body("3", "WEATHER", "RAIN", "   ")).sourceVersion()).isEqualTo("3");
			assertNoWrites();
		}

		@Test
		@DisplayName("사유·기상 세부·설명 중 하나만 달라도 실제 변경")
		void anySingleFieldChange() {
			for (var request : List.of(body("3", "WEATHER", "HEAT", "강수로 작업 취소"), body("4", "FARM_CIRCUMSTANCES", null, "강수로 작업 취소"),
					body("5", "FARM_CIRCUMSTANCES", null, "강수로 작업 취소 (보완)"), body("6", "OTHER", null, "강수로 작업 취소 (보완)"))) {
				var before = current.getSourceVersion();
				assertThat(service.update(EMPLOYER, ASSIGNMENT, request).sourceVersion()).isEqualTo(Long.toString(before + 1));
			}
			assertThat(saved).hasSize(4);
			assertThat(saved).extracting(WorkChangeVersion::getSequenceNo).containsExactly(41L, 42L, 43L, 44L);
		}

		@Test
		@DisplayName("설명 생략·공백은 기존 설명 삭제 (null로 실제 변경)")
		void omittedDetailDeletes() {
			var result = service.update(EMPLOYER, ASSIGNMENT, body("3", "WEATHER", "RAIN", null));
			assertThat(result.reasonDetail()).isNull();
			assertThat(result.sourceVersion()).isEqualTo("4");
			assertThat(current.getReasonDetail()).isNull();
			assertThat(saved.get(0).getReasonDetail()).isNull();
		}

		@Test
		@DisplayName("같은 버전 순차 요청: 첫 요청 변경 200 → 같은 요청 409 → 최신 버전으로 같은 내용 200(추가 버전 없음)")
		void sequentialSameVersion() {
			assertThat(service.update(EMPLOYER, ASSIGNMENT, wind).sourceVersion()).isEqualTo("4");
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, wind), HttpStatus.CONFLICT, "WORK_CHANGE_VERSION_CONFLICT");
			var reads = clock.reads;
			var again = service.update(EMPLOYER, ASSIGNMENT, body("4", "WEATHER", "WIND", "현장 확인 결과 강풍으로 작업 취소"));
			assertThat(again.sourceVersion()).isEqualTo("4");
			assertThat(clock.reads).isEqualTo(reads);
			assertThat(saved).hasSize(1);
			assertThat(stream.getLastSequence()).isEqualTo(41);
		}

		@Test
		@DisplayName("근무 종료 한참 뒤·오래된 조기 종료 기록도 기한 없이 보완")
		void noDeadline() {
			current = stored(Type.EARLY_ENDED, Reason.WEATHER, WeatherReason.RAIN, "최초", 1);
			ReflectionTestUtils.setField(current, "effectiveAt", LocalDateTime.parse("2026-11-30T05:00"));
			given(changes.findForUpdate(ASSIGNMENT)).willReturn(Optional.of(current));
			clock.now = Instant.parse("2031-01-01T00:00:00Z"); // 약정 종료 + 24시간을 훨씬 지난 시각
			var result = service.update(EMPLOYER, ASSIGNMENT, body("1", "FARM_CIRCUMSTANCES", null, "보완"));
			assertThat(result.sourceVersion()).isEqualTo("2");
			assertThat(result.changeType()).isEqualTo(Type.EARLY_ENDED);
			assertThat(result.effectiveAt()).isEqualTo(OffsetDateTime.parse("2026-11-30T14:00+09:00"));
			assertThat(current.getUpdatedAt()).isEqualTo(LocalDateTime.parse("2031-01-01T00:00"));
		}

		@Test
		@DisplayName("고용주 역할만: 근로자·회원 없음·알 수 없는 역할은 AccessDenied, 잠금 없음")
		void employerRoleOnly() {
			assertThatThrownBy(() -> service.update(WORKER, ASSIGNMENT, wind)).isInstanceOf(AccessDeniedException.class);
			given(members.findById(EMPLOYER)).willReturn(Optional.empty());
			assertThatThrownBy(() -> service.update(EMPLOYER, ASSIGNMENT, wind)).isInstanceOf(AccessDeniedException.class);
			given(members.findById(EMPLOYER)).willReturn(Optional.of(memberWithRoleCode(EMPLOYER, "ADMIN")));
			assertThatThrownBy(() -> service.update(EMPLOYER, ASSIGNMENT, wind)).isInstanceOf(AccessDeniedException.class);
			verifyNoInteractions(assignments, changes, streams, versions);
			assertThat(clock.reads).isZero();
		}

		@Test
		@DisplayName("타인 공고·없는 근무는 404 WORK_ASSIGNMENT_NOT_FOUND, 잠금 없음")
		void ownership() {
			given(members.findById(OTHER)).willReturn(Optional.of(member(OTHER, MemberRole.EMPLOYER)));
			expect(() -> service.update(OTHER, ASSIGNMENT, wind), HttpStatus.NOT_FOUND, "WORK_ASSIGNMENT_NOT_FOUND");
			given(assignments.findOwnership(ASSIGNMENT)).willReturn(Optional.empty());
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, wind), HttpStatus.NOT_FOUND, "WORK_ASSIGNMENT_NOT_FOUND");
			verifyNoInteractions(streams, changes, versions);
			verify(assignments, never()).findByIdForUpdate(anyLong());
		}

		@Test
		@DisplayName("입력 오류는 400, 회원·저장소 조회 전")
		void invalidInputFirst() {
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, null), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, body("03", "OTHER", null, null)), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, body("3", "WEATHER", null, null)), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, body("3", "OTHER", "RAIN", null)), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, body("3", "OTHER", null, "x".repeat(501))), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			expect(() -> service.update(0, ASSIGNMENT, wind), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			expect(() -> service.update(EMPLOYER, -1, wind), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
			verifyNoInteractions(members, assignments, changes, streams, versions);
		}

		@Test
		@DisplayName("스트림 잠금 실패 503(근무 잠금 전), 근무 잠금 없음 404, 변경 없음 404(새 기록 미생성)")
		void lockFailures() {
			given(streams.lockWorker(WORKER)).willReturn(Optional.empty());
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, wind), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			verify(assignments, never()).findByIdForUpdate(anyLong());
			given(streams.lockWorker(WORKER)).willReturn(Optional.of(stream));
			given(assignments.findByIdForUpdate(ASSIGNMENT)).willReturn(Optional.empty());
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, wind), HttpStatus.NOT_FOUND, "WORK_ASSIGNMENT_NOT_FOUND");
			verify(changes, never()).findForUpdate(anyLong());
			given(assignments.findByIdForUpdate(ASSIGNMENT)).willReturn(Optional.of(stored));
			given(changes.findForUpdate(ASSIGNMENT)).willReturn(Optional.empty());
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, wind), HttpStatus.NOT_FOUND, "WORK_CHANGE_NOT_FOUND");
			assertNoWrites();
			assertThat(stream.getLastSequence()).isEqualTo(40);
		}

		@Test
		@DisplayName("버전 소진: sourceVersion·발행 순번 Long.MAX_VALUE면 409 EXHAUSTED, Clock·저장·원본 수정 없음")
		void exhausted() {
			var max = Long.toString(Long.MAX_VALUE);
			ReflectionTestUtils.setField(current, "sourceVersion", Long.MAX_VALUE);
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, body(max, "OTHER", null, "변경")), HttpStatus.CONFLICT, "WORK_CHANGE_VERSION_EXHAUSTED");
			assertThat(current.getReasonCode()).isEqualTo(Reason.WEATHER);
			// 같은 내용은 소진과 무관하게 200
			assertThat(service.update(EMPLOYER, ASSIGNMENT, body(max, "WEATHER", "RAIN", "강수로 작업 취소")).sourceVersion()).isEqualTo(max);

			ReflectionTestUtils.setField(current, "sourceVersion", 3L);
			ReflectionTestUtils.setField(stream, "lastSequence", Long.MAX_VALUE);
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, wind), HttpStatus.CONFLICT, "WORK_CHANGE_VERSION_EXHAUSTED");
			assertThat(current.getSourceVersion()).isEqualTo(3);
			assertNoWrites();
		}

		@Test
		@DisplayName("Long.MAX_VALUE - 1 버전·순번은 마지막 한 번 보완 가능")
		void lastIncrement() {
			ReflectionTestUtils.setField(current, "sourceVersion", Long.MAX_VALUE - 1);
			ReflectionTestUtils.setField(stream, "lastSequence", Long.MAX_VALUE - 1);
			var result = service.update(EMPLOYER, ASSIGNMENT, body(Long.toString(Long.MAX_VALUE - 1), "OTHER", null, "마지막"));
			assertThat(result.sourceVersion()).isEqualTo(Long.toString(Long.MAX_VALUE));
			assertThat(saved.get(0).getSequenceNo()).isEqualTo(Long.MAX_VALUE);
		}

		@Test
		@DisplayName("버전 저장 실패(무결성·DB 장애)는 그대로 전파 (메모리 엔티티 복구는 기대하지 않음)")
		void saveFailuresPropagate() {
			willThrow(new DataIntegrityViolationException("dup")).given(versions).saveAndFlush(any());
			assertThatThrownBy(() -> service.update(EMPLOYER, ASSIGNMENT, wind)).isInstanceOf(DataIntegrityViolationException.class);
			// 직접 생성한 서비스라 롤백이 없다: 메모리 원본은 revise된 상태로 남는다(실제 복구는 DB 트랜잭션 몫, 여기서 검증하지 않음).
			assertThat(current.getSourceVersion()).isEqualTo(4);
			// 다음 시도는 새로 읽은 원본(버전 3·기존 내용)으로 흉내 낸다.
			current = stored(Type.CANCELLED, Reason.WEATHER, WeatherReason.RAIN, "강수로 작업 취소", 3);
			given(changes.findForUpdate(ASSIGNMENT)).willReturn(Optional.of(current));
			willThrow(new DataAccessResourceFailureException("down")).given(versions).saveAndFlush(any());
			assertThatThrownBy(() -> service.update(EMPLOYER, ASSIGNMENT, wind)).isInstanceOf(DataAccessResourceFailureException.class);
			willThrow(new DataAccessResourceFailureException("lock")).given(streams).lockWorker(anyLong());
			assertThatThrownBy(() -> service.update(EMPLOYER, ASSIGNMENT, wind)).isInstanceOf(DataAccessResourceFailureException.class);
		}

		@Test
		@DisplayName("약정 해석 불가면 실제 변경 전 503, 저장 없음")
		void brokenAgreementBeforeWrite() {
			ReflectionTestUtils.setField(stored, "agreedTimeZone", "Mars/Base");
			expect(() -> service.update(EMPLOYER, ASSIGNMENT, wind), HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE");
			assertNoWrites();
			assertThat(current.getSourceVersion()).isEqualTo(3);
		}
	}

	@Test
	@DisplayName("트랜잭션 선언: 조회 readOnly·REPEATABLE_READ, 보완 READ_COMMITTED (실제 프록시 동작은 미검증)")
	void transactionAnnotations() throws Exception {
		Method find = WorkChangeReasonService.class.getMethod("find", long.class, long.class);
		Method update = WorkChangeReasonService.class.getMethod("update", long.class, long.class, WorkChangeReasonRequest.class);
		var read = find.getAnnotation(Transactional.class);
		assertThat(read.readOnly()).isTrue();
		assertThat(read.isolation()).isEqualTo(Isolation.REPEATABLE_READ);
		var write = update.getAnnotation(Transactional.class);
		assertThat(write.readOnly()).isFalse();
		assertThat(write.isolation()).isEqualTo(Isolation.READ_COMMITTED);
		assertThat(write.noRollbackFor()).isEmpty();
		assertThat(write.noRollbackForClassName()).isEmpty();
		verifyNoMoreInteractions(members);
	}
}
