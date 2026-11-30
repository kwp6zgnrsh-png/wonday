package com.wonday.farm.job.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.job.dto.UpdateWorkGroupRequest;
import com.wonday.farm.job.dto.UpdateWorkGroupRequest.ExpectedSchedule;
import com.wonday.farm.job.dto.UpdatedWorkGroupResponse;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.entity.WorkScheduleRevision;
import com.wonday.farm.job.exception.JobPostingException;
import com.wonday.farm.job.exception.WorkScheduleUpdateException;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.job.repository.WorkScheduleRevisionRepository;
import com.wonday.farm.job.testsupport.JobPostingFixtures;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 작업군 전용 수정 서비스. 실제 서비스·공고·일정·이력 엔티티, 저장소는 mock, 시계는 고정.
// mock 저장소는 다음을 증명하지 않는다(통합 검증 대상): findOwnedForUpdate의 소유자 필터·비관적 잠금,
// findAllForWorkGroupUpdate의 잠금·ID 정렬, countOccupyingAssignments의 CANCELLED 제외 SQL,
// 이력 유니크 제약, 트랜잭션 롤백·잠금 경합. 저장 호출 순서와 도메인 객체 변화만 확인한다.
@DisplayName("작업군 수정 서비스 (저장소 mock·고정 Clock)")
class WorkGroupUpdateServiceTest {
	private static final long EMPLOYER_ID = 10L, POSTING_ID = 1L, FIRST = 11L, SECOND = 12L;
	// GMT+9 2026-12-01 09:00 = UTC 2026-12-01T00:00:00Z. 나노초는 마이크로초로 절삭되어 비교된다.
	private static final Instant NOW = Instant.parse("2026-12-01T00:00:00.000000900Z");
	private static final LocalDateTime NOW_UTC = LocalDateTime.parse("2026-12-01T00:00:00");

	private final MemberRepository members = mock(MemberRepository.class);
	private final JobPostingRepository postings = mock(JobPostingRepository.class);
	private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
	private final WorkScheduleRevisionRepository revisions = mock(WorkScheduleRevisionRepository.class);
	private final WorkGroupUpdateService service =
		new WorkGroupUpdateService(members, postings, schedules, revisions, Clock.fixed(NOW, ZoneOffset.UTC));
	private final List<WorkScheduleRevision> saved = new ArrayList<>();
	private final List<String> groupAtSave = new ArrayList<>();
	private JobPosting posting;
	private WorkSchedule first, second;

	@BeforeEach
	void ownedPostingWithTwoDates() {
		var employer = new Member("member-10", "hash", "가상 고용주", MemberRole.EMPLOYER);
		ReflectionTestUtils.setField(employer, "id", EMPLOYER_ID);
		posting = new JobPosting(employer, JobPostingFixtures.request("GMT+9", JobPostingFixtures.defaultSchedule()));
		ReflectionTestUtils.setField(posting, "id", POSTING_ID);
		first = date(FIRST, "2026-12-10", 2);
		second = date(SECOND, "2026-12-11", 1);
		given(members.findById(EMPLOYER_ID)).willReturn(Optional.of(employer));
		given(postings.findOwnedForUpdate(POSTING_ID, EMPLOYER_ID)).willReturn(Optional.of(posting));
		given(schedules.findAllForWorkGroupUpdate(POSTING_ID)).willAnswer(call -> new ArrayList<>(List.of(first, second)));
		given(schedules.countOccupyingAssignments(anyLong())).willReturn(0L);
		given(revisions.existsByWorkSchedule_IdAndTermsVersion(anyLong(), org.mockito.ArgumentMatchers.anyInt())).willReturn(false);
		given(revisions.save(any())).willAnswer(call -> {
			saved.add(call.getArgument(0));
			groupAtSave.add(posting.getWorkGroupId());
			return call.getArgument(0);
		});
	}

	private WorkSchedule date(long id, String day, int version) {
		var schedule = new WorkSchedule(posting, JobPostingFixtures.schedule(day, day + "T08:00", day + "T17:00",
			day + "T12:00", day + "T13:00"));
		ReflectionTestUtils.setField(schedule, "id", id);
		ReflectionTestUtils.setField(schedule, "termsVersion", version);
		return schedule;
	}

	private static UpdateWorkGroupRequest request(String group, ExpectedSchedule... expected) {
		return new UpdateWorkGroupRequest(group, Arrays.asList(expected));
	}
	private static ExpectedSchedule v(Long id, Integer version) { return new ExpectedSchedule(id, version); }
	private UpdateWorkGroupRequest latest(String group) { return request(group, v(FIRST, 2), v(SECOND, 1)); }
	private UpdatedWorkGroupResponse update(UpdateWorkGroupRequest request) { return service.update(EMPLOYER_ID, POSTING_ID, request); }

	private static void error(ThrowingCallable call, int status, String code) {
		assertThatThrownBy(call).isInstanceOfSatisfying(WorkScheduleUpdateException.class, e -> {
			assertThat(e.status().value()).isEqualTo(status);
			assertThat(e.code()).isEqualTo(code);
			assertThat(e.getMessage()).isNotBlank();
		});
	}
	private static void badRequest(ThrowingCallable call, String code, String field) {
		assertThatThrownBy(call).isInstanceOfSatisfying(JobPostingException.class, e -> {
			assertThat(e.code()).isEqualTo(code);
			assertThat(e.field()).isEqualTo(field);
			assertThat(e.getMessage()).isNotBlank();
		});
	}
	// 실패 시 공고·일정·이력이 그대로인지
	private void nothingChanged(String group, int firstVersion, int secondVersion) {
		assertThat(posting.getWorkGroupId()).isEqualTo(group);
		assertThat(first.getTermsVersion()).isEqualTo(firstVersion);
		assertThat(second.getTermsVersion()).isEqualTo(secondVersion);
		verify(revisions, never()).save(any());
	}

	@Test
	@DisplayName("선언: update는 READ_COMMITTED 쓰기 트랜잭션 (실제 롤백은 확인하지 않음)")
	void transactional() throws Exception {
		var tx = WorkGroupUpdateService.class.getMethod("update", long.class, long.class, UpdateWorkGroupRequest.class)
			.getAnnotation(Transactional.class);
		assertThat(tx).isNotNull();
		assertThat(tx.isolation()).isEqualTo(Isolation.READ_COMMITTED);
		assertThat(tx.readOnly()).isFalse();
	}

	@Nested
	@DisplayName("실제 변경")
	class Change {
		@Test
		@DisplayName("다른 작업군: changed=true·새 값, 대상 일정 버전 각각 +1, ID·상태 유지, 공고 → 일정 순서로 조회")
		void changes() {
			var response = update(latest("FACILITY_HARVEST"));

			assertThat(response).isEqualTo(new UpdatedWorkGroupResponse(POSTING_ID, "FACILITY_HARVEST", true, List.of(
				new UpdatedWorkGroupResponse.Schedule(FIRST, 3, true), new UpdatedWorkGroupResponse.Schedule(SECOND, 2, true))));
			assertThat(posting.getWorkGroupId()).isEqualTo("FACILITY_HARVEST");
			assertThat(first.getTermsVersion()).isEqualTo(3);
			assertThat(second.getTermsVersion()).isEqualTo(2);
			assertThat(first.getId()).isEqualTo(FIRST);
			assertThat(first.getStatus()).isEqualTo(WorkSchedule.Status.OPEN);
			assertThat(first.getWorkDate()).isEqualTo(LocalDate.parse("2026-12-10"));
			assertThat(first.getPlannedStartAt()).isEqualTo(LocalDateTime.parse("2026-12-10T08:00"));
			assertThat(posting.getCropCode()).isEqualTo(JobPostingFixtures.request("GMT+9").cropCode());
			var order = inOrder(members, postings, schedules, revisions);
			order.verify(members).findById(EMPLOYER_ID);
			order.verify(postings).findOwnedForUpdate(POSTING_ID, EMPLOYER_ID);
			order.verify(schedules).findAllForWorkGroupUpdate(POSTING_ID);
			order.verify(revisions, org.mockito.Mockito.atLeastOnce()).save(any());
		}

		@Test
		@DisplayName("이력: 변경 전 BASELINE을 모두 먼저 저장(이전 작업군), 그다음 UPDATED(새 작업군·증가 버전·변경자·시각)")
		void revisions() {
			update(latest("FACILITY_HARVEST"));

			assertThat(saved).extracting(r -> r.getWorkSchedule().getId(), WorkScheduleRevision::getRevisionType,
					WorkScheduleRevision::getTermsVersion, WorkScheduleRevision::getWorkGroupId, WorkScheduleRevision::getActorId)
				.containsExactly(
					org.assertj.core.groups.Tuple.tuple(FIRST, WorkScheduleRevision.Type.BASELINE, 2, "OPEN_FIELD_HARVEST", null),
					org.assertj.core.groups.Tuple.tuple(SECOND, WorkScheduleRevision.Type.BASELINE, 1, "OPEN_FIELD_HARVEST", null),
					org.assertj.core.groups.Tuple.tuple(FIRST, WorkScheduleRevision.Type.UPDATED, 3, "FACILITY_HARVEST", EMPLOYER_ID),
					org.assertj.core.groups.Tuple.tuple(SECOND, WorkScheduleRevision.Type.UPDATED, 2, "FACILITY_HARVEST", EMPLOYER_ID));
			// 모든 BASELINE은 공고 작업군을 바꾸기 전에 저장됐다.
			assertThat(groupAtSave).containsExactly("OPEN_FIELD_HARVEST", "OPEN_FIELD_HARVEST", "FACILITY_HARVEST", "FACILITY_HARVEST");
			assertThat(saved).allSatisfy(r -> assertThat(r.getRecordedAtUtc()).isEqualTo(NOW_UTC));
			assertThat(saved.get(0).getCropCode()).isEqualTo(posting.getCropCode());
		}

		@Test
		@DisplayName("이미 있는 버전 이력은 다시 만들거나 덮어쓰지 않음(없는 일정만 BASELINE)")
		void existingRevisionKept() {
			given(revisions.existsByWorkSchedule_IdAndTermsVersion(FIRST, 2)).willReturn(true);
			update(latest("FACILITY_HARVEST"));
			assertThat(saved).extracting(r -> r.getWorkSchedule().getId(), WorkScheduleRevision::getRevisionType)
				.containsExactly(org.assertj.core.groups.Tuple.tuple(SECOND, WorkScheduleRevision.Type.BASELINE),
					org.assertj.core.groups.Tuple.tuple(FIRST, WorkScheduleRevision.Type.UPDATED),
					org.assertj.core.groups.Tuple.tuple(SECOND, WorkScheduleRevision.Type.UPDATED));
		}

		@Test
		@DisplayName("기존 null 작업군 공고: 변경 전 BASELINE에 null 보존, UPDATED에 새 값")
		void legacyNull() {
			ReflectionTestUtils.setField(posting, "workGroupId", null);
			update(latest("OPEN_FIELD_TRANSPLANTING"));
			assertThat(saved.get(0).getRevisionType()).isEqualTo(WorkScheduleRevision.Type.BASELINE);
			assertThat(saved.get(0).getWorkGroupId()).isNull();
			assertThat(saved.get(1).getWorkGroupId()).isNull();
			assertThat(saved.get(2).getWorkGroupId()).isEqualTo("OPEN_FIELD_TRANSPLANTING");
		}

		@ParameterizedTest(name = "{0}")
		@EnumSource(value = WorkSchedule.Status.class, names = {"OPEN", "PAUSED", "CLOSED"})
		@DisplayName("OPEN·PAUSED·CLOSED 날짜는 변경 대상(상태는 그대로 유지, 모집 자동 재개 없음)")
		void editableStatuses(WorkSchedule.Status status) {
			ReflectionTestUtils.setField(first, "status", status);
			var response = update(latest("FACILITY_HARVEST"));
			assertThat(response.schedules().getFirst().changed()).isTrue();
			assertThat(first.getTermsVersion()).isEqualTo(3);
			assertThat(first.getStatus()).isEqualTo(status);
		}

		@Test
		@DisplayName("REMOVED 날짜: 확인 목록에는 포함, 버전 증가·UPDATED 없음, 기준 이력만 보존, 시작했어도 막지 않음")
		void removedDate() {
			ReflectionTestUtils.setField(second, "status", WorkSchedule.Status.REMOVED);
			ReflectionTestUtils.setField(second, "plannedStartAt", LocalDateTime.parse("2026-11-20T08:00"));
			var response = update(latest("FACILITY_HARVEST"));
			assertThat(response.schedules()).containsExactly(new UpdatedWorkGroupResponse.Schedule(FIRST, 3, true),
				new UpdatedWorkGroupResponse.Schedule(SECOND, 1, false));
			assertThat(second.getTermsVersion()).isEqualTo(1);
			assertThat(second.getStatus()).isEqualTo(WorkSchedule.Status.REMOVED);
			assertThat(saved).filteredOn(r -> r.getWorkSchedule().getId() == SECOND)
				.extracting(WorkScheduleRevision::getRevisionType).containsExactly(WorkScheduleRevision.Type.BASELINE);
		}

		@Test
		@DisplayName("시작 시각 1마이크로초 전이면 변경 가능")
		void justBeforeStart() {
			ReflectionTestUtils.setField(second, "plannedStartAt", LocalDateTime.parse("2026-12-01T09:00:00.000001"));
			assertThat(update(latest("FACILITY_HARVEST")).changed()).isTrue();
		}
	}

	@Nested
	@DisplayName("같은 내용 재요청")
	class SameGroup {
		@Test
		@DisplayName("최신 버전·같은 작업군: 200 changed=false, 버전·이력 추가 없음")
		void unchanged() {
			var response = update(latest("OPEN_FIELD_HARVEST"));
			assertThat(response).isEqualTo(new UpdatedWorkGroupResponse(POSTING_ID, "OPEN_FIELD_HARVEST", false, List.of(
				new UpdatedWorkGroupResponse.Schedule(FIRST, 2, false), new UpdatedWorkGroupResponse.Schedule(SECOND, 1, false))));
			nothingChanged("OPEN_FIELD_HARVEST", 2, 1);
		}

		@Test
		@DisplayName("확정 근무가 있거나 이미 시작했어도 같은 작업군 재저장은 변경 없는 200")
		void unchangedEvenWhenConfirmedOrStarted() {
			given(schedules.countOccupyingAssignments(anyLong())).willReturn(1L);
			ReflectionTestUtils.setField(first, "plannedStartAt", LocalDateTime.parse("2026-11-30T08:00"));
			assertThat(update(latest("OPEN_FIELD_HARVEST")).changed()).isFalse();
			nothingChanged("OPEN_FIELD_HARVEST", 2, 1);
		}

		@Test
		@DisplayName("같은 작업군이어도 오래된 버전이면 SCHEDULE_VERSION_CONFLICT 409가 먼저")
		void staleVersionFirst() {
			error(() -> update(request("OPEN_FIELD_HARVEST", v(FIRST, 1), v(SECOND, 1))), 409, "SCHEDULE_VERSION_CONFLICT");
			nothingChanged("OPEN_FIELD_HARVEST", 2, 1);
		}
	}

	@Nested
	@DisplayName("버전 확인 목록")
	class Versions {
		@Test
		@DisplayName("일정 누락·추가(다른 일정 ID)·버전 불일치는 전체 409 SCHEDULE_VERSION_CONFLICT, 변경 없음")
		void conflicts() {
			for (var request : List.of(request("FACILITY_HARVEST", v(FIRST, 2)),
					request("FACILITY_HARVEST", v(FIRST, 2), v(SECOND, 1), v(99L, 1)),
					request("FACILITY_HARVEST", v(FIRST, 2), v(99L, 1)),
					request("FACILITY_HARVEST", v(FIRST, 2), v(SECOND, 2)),
					request("FACILITY_HARVEST", v(FIRST, 3), v(SECOND, 1)))) {
				error(() -> update(request), 409, "SCHEDULE_VERSION_CONFLICT");
			}
			nothingChanged("OPEN_FIELD_HARVEST", 2, 1);
			verify(schedules, never()).countOccupyingAssignments(anyLong());
		}

		@Test
		@DisplayName("모집 취소 날짜를 확인 목록에서 빼면 409 (공고 전체 일정 기준)")
		void removedMustBeListed() {
			ReflectionTestUtils.setField(second, "status", WorkSchedule.Status.REMOVED);
			error(() -> update(request("FACILITY_HARVEST", v(FIRST, 2))), 409, "SCHEDULE_VERSION_CONFLICT");
			nothingChanged("OPEN_FIELD_HARVEST", 2, 1);
		}

		@Test
		@DisplayName("빈 목록·null 목록·null 요소·ID/버전 null·0·음수·중복 ID → 400 INVALID_EXPECTED_SCHEDULES(expectedSchedules)")
		void invalidList() {
			var bad = new ArrayList<UpdateWorkGroupRequest>();
			bad.add(new UpdateWorkGroupRequest("FACILITY_HARVEST", null));
			bad.add(request("FACILITY_HARVEST"));
			bad.add(request("FACILITY_HARVEST", v(FIRST, 2), null));
			bad.add(request("FACILITY_HARVEST", v(null, 2), v(SECOND, 1)));
			bad.add(request("FACILITY_HARVEST", v(0L, 2), v(SECOND, 1)));
			bad.add(request("FACILITY_HARVEST", v(-11L, 2), v(SECOND, 1)));
			bad.add(request("FACILITY_HARVEST", v(FIRST, null), v(SECOND, 1)));
			bad.add(request("FACILITY_HARVEST", v(FIRST, 0), v(SECOND, 1)));
			bad.add(request("FACILITY_HARVEST", v(FIRST, -2), v(SECOND, 1)));
			bad.add(request("FACILITY_HARVEST", v(FIRST, 2), v(FIRST, 2)));
			bad.add(request("FACILITY_HARVEST", v(FIRST, 2), v(SECOND, 1), v(SECOND, 1)));
			for (var request : bad) badRequest(() -> update(request), "INVALID_EXPECTED_SCHEDULES", "expectedSchedules");
			nothingChanged("OPEN_FIELD_HARVEST", 2, 1);
		}
	}

	@Nested
	@DisplayName("권한·입력")
	class Access {
		@Test
		@DisplayName("회원 없음·근로자 → AccessDenied(403), 공고 잠금 없음")
		void role() {
			given(members.findById(EMPLOYER_ID)).willReturn(Optional.empty());
			assertThatThrownBy(() -> update(latest("FACILITY_HARVEST"))).isInstanceOf(AccessDeniedException.class);
			var worker = new Member("w", "h", "가상 근로자", MemberRole.WORKER);
			given(members.findById(EMPLOYER_ID)).willReturn(Optional.of(worker));
			assertThatThrownBy(() -> update(latest("FACILITY_HARVEST"))).isInstanceOf(AccessDeniedException.class);
			verify(postings, never()).findOwnedForUpdate(anyLong(), anyLong());
		}

		@Test
		@DisplayName("타인 공고·없는 공고 → 404 JOB_POSTING_NOT_FOUND, 일정 조회 없음")
		void notOwned() {
			given(postings.findOwnedForUpdate(POSTING_ID, EMPLOYER_ID)).willReturn(Optional.empty());
			error(() -> update(latest("FACILITY_HARVEST")), 404, "JOB_POSTING_NOT_FOUND");
			verify(schedules, never()).findAllForWorkGroupUpdate(anyLong());
			verify(revisions, never()).save(any());
		}

		@ParameterizedTest(name = "postingId={0}")
		@ValueSource(longs = {0, -1})
		@DisplayName("잘못된 공고 ID → 400 INVALID_REQUEST(jobPostingId), 잠금 없음")
		void invalidPostingId(long id) {
			badRequest(() -> service.update(EMPLOYER_ID, id, latest("FACILITY_HARVEST")), "INVALID_REQUEST", "jobPostingId");
			verify(postings, never()).findOwnedForUpdate(anyLong(), anyLong());
		}

		@Test
		@DisplayName("요청 null → 400 INVALID_REQUEST")
		void nullRequest() {
			assertThatThrownBy(() -> update(null)).isInstanceOfSatisfying(JobPostingException.class,
				e -> assertThat(e.code()).isEqualTo("INVALID_REQUEST"));
		}

		@ParameterizedTest(name = "[{0}]")
		@NullSource
		@ValueSource(strings = {"", " ", "facility_harvest", " FACILITY_HARVEST", "FACILITY_HARVEST ", "UNKNOWN"})
		@DisplayName("서비스 직접 호출의 잘못된 작업군 → 400 INVALID_WORK_GROUP, 공고 잠금 없음")
		void invalidGroup(String group) {
			badRequest(() -> update(latest(group)), "INVALID_WORK_GROUP", "workGroupId");
			verify(postings, never()).findOwnedForUpdate(anyLong(), anyLong());
		}
	}

	@Nested
	@DisplayName("확정 근무·시작·상태·버전 상한")
	class Guards {
		@Test
		@DisplayName("실제 변경인데 확정 근무(점유 집계 > 0)가 한 날짜라도 있으면 409 JOB_POSTING_ALREADY_CONFIRMED, 저장 없음")
		void confirmed() {
			given(schedules.countOccupyingAssignments(SECOND)).willReturn(1L);
			error(() -> update(latest("FACILITY_HARVEST")), 409, "JOB_POSTING_ALREADY_CONFIRMED");
			nothingChanged("OPEN_FIELD_HARVEST", 2, 1);
		}

		@Test
		@DisplayName("확정 근무 검사는 모집 취소 날짜의 점유 집계도 포함")
		void confirmedOnRemovedDate() {
			ReflectionTestUtils.setField(second, "status", WorkSchedule.Status.REMOVED);
			given(schedules.countOccupyingAssignments(SECOND)).willReturn(1L);
			error(() -> update(latest("FACILITY_HARVEST")), 409, "JOB_POSTING_ALREADY_CONFIRMED");
		}

		@Test
		@DisplayName("두 번째 날짜의 시작 시각과 정확히 같은 시각 → 전체 409 WORK_ALREADY_STARTED, 첫 날짜도 변경 없음")
		void exactStart() {
			ReflectionTestUtils.setField(second, "plannedStartAt", LocalDateTime.parse("2026-12-01T09:00"));
			error(() -> update(latest("FACILITY_HARVEST")), 409, "WORK_ALREADY_STARTED");
			nothingChanged("OPEN_FIELD_HARVEST", 2, 1);
		}

		@Test
		@DisplayName("이미 시작한 날짜(과거) → 409 WORK_ALREADY_STARTED")
		void started() {
			ReflectionTestUtils.setField(first, "plannedStartAt", LocalDateTime.parse("2026-11-30T08:00"));
			error(() -> update(latest("FACILITY_HARVEST")), 409, "WORK_ALREADY_STARTED");
			nothingChanged("OPEN_FIELD_HARVEST", 2, 1);
		}

		@Test
		@DisplayName("모든 날짜가 REMOVED → 409 WORK_GROUP_NOT_EDITABLE, 저장 없음")
		void noTarget() {
			ReflectionTestUtils.setField(first, "status", WorkSchedule.Status.REMOVED);
			ReflectionTestUtils.setField(second, "status", WorkSchedule.Status.REMOVED);
			error(() -> update(latest("FACILITY_HARVEST")), 409, "WORK_GROUP_NOT_EDITABLE");
			nothingChanged("OPEN_FIELD_HARVEST", 2, 1);
		}

		@Test
		@DisplayName("두 번째 날짜 버전이 상한(Integer.MAX_VALUE) → 409 SCHEDULE_VERSION_EXHAUSTED, 첫 날짜도 변경 없음")
		void exhausted() {
			ReflectionTestUtils.setField(second, "termsVersion", Integer.MAX_VALUE);
			error(() -> update(request("FACILITY_HARVEST", v(FIRST, 2), v(SECOND, Integer.MAX_VALUE))), 409, "SCHEDULE_VERSION_EXHAUSTED");
			nothingChanged("OPEN_FIELD_HARVEST", 2, Integer.MAX_VALUE);
		}

		@ParameterizedTest(name = "timeZone=[{0}]")
		@NullSource
		@ValueSource(strings = {"", "Invalid/Zone", "GMT+99"})
		@DisplayName("공고 시간대 없음·잘못됨 → 409 TIME_ZONE_UNAVAILABLE, 저장 없음")
		void timeZone(String zone) {
			ReflectionTestUtils.setField(posting, "timeZone", zone);
			error(() -> update(latest("FACILITY_HARVEST")), 409, "TIME_ZONE_UNAVAILABLE");
			nothingChanged("OPEN_FIELD_HARVEST", 2, 1);
		}
	}
}
