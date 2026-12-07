package com.wonday.farm.notification;

import static com.wonday.farm.notification.NotificationTestSupport.normalized;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

import com.wonday.farm.application.service.ApplicationWithdrawalService;
import com.wonday.farm.application.service.ConditionConfirmationService;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.entity.WorkChange.Reason;
import com.wonday.farm.change.entity.WorkChange.WeatherReason;
import com.wonday.farm.insurance.repository.ChangeStreamRepository;
import com.wonday.farm.change.repository.WorkChangeRepository;
import com.wonday.farm.insurance.repository.WorkChangeVersionRepository;
import com.wonday.farm.change.service.WorkChangeRecorder;
import com.wonday.farm.change.testsupport.CancelAllWorld;
import com.wonday.farm.insurance.testsupport.InsuranceFixtures;
import com.wonday.farm.job.dto.CancelWorkScheduleRequest;
import com.wonday.farm.job.dto.UpdateWorkGroupRequest;
import com.wonday.farm.job.dto.UpdateWorkScheduleRequest;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.job.repository.WorkScheduleRevisionRepository;
import com.wonday.farm.job.service.WorkGroupUpdateService;
import com.wonday.farm.job.service.WorkScheduleCancelService;
import com.wonday.farm.job.service.WorkScheduleUpdateService;
import com.wonday.farm.job.testsupport.JobPostingFixtures;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.salary.payment.service.SalaryPaymentCreationService;
import com.wonday.farm.notification.NotificationTestSupport.FakeJdbc;
import com.wonday.farm.work.dto.TermsVersionRequest;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.repository.WorkAssignmentRepository;
import com.wonday.farm.work.service.WorkCompletionService;
import com.wonday.farm.work.service.WorkSelectionService;
import com.wonday.farm.work.testsupport.RecruitmentCloseWorld;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

// 근로자 알림 신규 성공 경계 단위 테스트(검증자 작성, 2026-12-04).
// 각 업무 서비스는 기존 단위 테스트와 같은 방식(저장소 mock·실제 엔티티·고정 Clock)으로 직접 만들고 NotificationWriter mock을 주입한다.
// NotificationWriter는 가짜 JDBC·EntityManager mock으로 SQL 문자열·인자·flush 순서만 본다.
// 실제 DB 롤백·UNIQUE 위반·ON DUPLICATE KEY·INSERT…SELECT 결과는 검증하지 않는다.
@DisplayName("근로자 알림 신규 성공 경계 (mock·정적 확인)")
class WorkerNotificationEventsTest {

	@Nested
	@DisplayName("선정")
	class Selection {
		private final MemberRepository members = mock(MemberRepository.class);
		private final JobPostingRepository postings = mock(JobPostingRepository.class);
		private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
		private final com.wonday.farm.application.repository.JobApplicationRepository applications = mock(com.wonday.farm.application.repository.JobApplicationRepository.class);
		private final com.wonday.farm.application.repository.ApplicationConditionAcknowledgementRepository acks = mock(com.wonday.farm.application.repository.ApplicationConditionAcknowledgementRepository.class);
		private final com.wonday.farm.work.repository.WorkSelectionRepository assignments = mock(com.wonday.farm.work.repository.WorkSelectionRepository.class);
		private final WorkChangeRepository changes = mock(WorkChangeRepository.class);
		private final NotificationWriter writer = mock(NotificationWriter.class);
		private WorkSchedule schedule;

		private WorkSelectionService service() {
			var s = new WorkSelectionService(members, postings, schedules, applications, acks, assignments, changes, SelectionFixtures.clock(SelectionFixtures.NOW));
			s.setNotifications(writer);
			return s;
		}

		@BeforeEach
		void pending() {
			var posting = SelectionFixtures.posting(2);
			schedule = SelectionFixtures.schedule(posting, WorkSchedule.Status.OPEN, 3);
			given(members.findById(SelectionFixtures.EMPLOYER)).willReturn(Optional.of(SelectionFixtures.member(SelectionFixtures.EMPLOYER, MemberRole.EMPLOYER)));
			given(members.findById(SelectionFixtures.WORKER)).willReturn(Optional.of(SelectionFixtures.member(SelectionFixtures.WORKER, MemberRole.WORKER)));
			given(postings.findOwnedForUpdate(SelectionFixtures.POSTING, SelectionFixtures.EMPLOYER)).willReturn(Optional.of(posting));
			given(schedules.findByIdAndJobPosting_Id(SelectionFixtures.SCHEDULE, SelectionFixtures.POSTING)).willReturn(Optional.of(schedule));
			given(applications.findScopedForUpdate(SelectionFixtures.APPLICATION, SelectionFixtures.SCHEDULE)).willReturn(Optional.of(SelectionFixtures.application(3, "PENDING", true)));
			given(assignments.findByApplicationForUpdate(SelectionFixtures.APPLICATION)).willReturn(Optional.empty());
			given(schedules.countOccupyingAssignments(SelectionFixtures.SCHEDULE)).willReturn(1L);
			given(applications.findBlockingAssignment(SelectionFixtures.WORKER, SelectionFixtures.SCHEDULE)).willReturn(Optional.empty());
			given(acks.findByApplicationIdAndTermsVersion(anyLong(), anyInt())).willReturn(Optional.empty());
			given(assignments.saveAndFlush(any())).willAnswer(i -> { WorkAssignment a = i.getArgument(0); ReflectionTestUtils.setField(a, "id", 7001L); return a; });
		}

		private WorkSelectionService.Result select() {
			return service().select(SelectionFixtures.EMPLOYER, SelectionFixtures.POSTING, SelectionFixtures.SCHEDULE, SelectionFixtures.APPLICATION, new TermsVersionRequest(3));
		}

		@Test
		@DisplayName("새 선정: 약정 저장 뒤 selected(지원 ID, 약정 ID) 1회")
		void newSelection() {
			assertThat(select().replayed()).isFalse();
			var order = inOrder(assignments, writer);
			order.verify(assignments).saveAndFlush(any());
			order.verify(writer).selected(SelectionFixtures.APPLICATION, 7001L);
			verifyNoMoreInteractions(writer);
		}

		@Test
		@DisplayName("기존 약정이 있는 같은 선정 재요청은 알림 없음")
		void replay() {
			var app = SelectionFixtures.application(3, "SELECTED", true);
			given(applications.findScopedForUpdate(SelectionFixtures.APPLICATION, SelectionFixtures.SCHEDULE)).willReturn(Optional.of(app));
			given(assignments.findByApplicationForUpdate(SelectionFixtures.APPLICATION)).willReturn(Optional.of(SelectionFixtures.assignment(7001L, schedule, SelectionFixtures.NOW_UTC)));
			given(changes.findForUpdate(7001L)).willReturn(Optional.empty());
			assertThat(select().replayed()).isTrue();
			verifyNoInteractions(writer);
		}

		@Test
		@DisplayName("정원 마감·과거 회차 지원은 실패하고 알림 없음")
		void failures() {
			given(schedules.countOccupyingAssignments(SelectionFixtures.SCHEDULE)).willReturn(2L);
			assertThatThrownBy(this::select).isNotNull();
			given(schedules.countOccupyingAssignments(SelectionFixtures.SCHEDULE)).willReturn(1L);
			given(applications.findScopedForUpdate(SelectionFixtures.APPLICATION, SelectionFixtures.SCHEDULE)).willReturn(Optional.of(SelectionFixtures.application(3, "PENDING", false)));
			assertThatThrownBy(this::select).isNotNull();
			verifyNoInteractions(writer);
		}

		@Test
		@DisplayName("알림 저장 실패는 선정 실패로 전파(같은 트랜잭션 롤백 전제, 실제 롤백 미검증)")
		void propagates() {
			org.mockito.BDDMockito.willThrow(new DataIntegrityViolationException("가상")).given(writer).selected(anyLong(), anyLong());
			assertThatThrownBy(this::select).isInstanceOf(DataIntegrityViolationException.class);
		}
	}

	@Nested
	@DisplayName("모집 마감 미선정")
	class RecruitmentClose {
		private final NotificationWriter writer = mock(NotificationWriter.class);

		@Test
		@DisplayName("현재 회차 PENDING만 closed(지원 ID, 마감 ID), 선정·기존 미선정·과거 회차는 없음, 같은 키 재요청·이미 CLOSED 새 요청은 추가 없음")
		void closeOnlyPending() {
			var w = new RecruitmentCloseWorld().normal();
			w.service.setNotifications(writer);
			var request = w.latest();
			var first = w.service.close(w.employer, w.postingId, w.scheduleId, RecruitmentCloseWorld.KEY, request);
			verify(writer).closed(8004L, first.closureId());
			verifyNoMoreInteractions(writer);
			clearInvocations(writer);
			w.service.close(w.employer, w.postingId, w.scheduleId, RecruitmentCloseWorld.KEY, request);
			w.service.close(w.employer, w.postingId, w.scheduleId, RecruitmentCloseWorld.KEY2, w.latest());
			verifyNoInteractions(writer);
		}
	}

	@Nested
	@DisplayName("날짜 전체 근무 취소")
	class CancelAll {
		private final NotificationWriter writer = mock(NotificationWriter.class);

		@Test
		@DisplayName("대기자는 cancelledPending(지원 ID, all:일정), 새로 취소된 확정 근무만 assignmentChanged(약정, 변경, false), 기존 취소·과거 회차는 없음")
		void cancelAll() {
			var w = new CancelAllWorld().normal();
			w.service.setNotifications(writer);
			w.service.cancel(CancelAllWorld.EMPLOYER, CancelAllWorld.POSTING, CancelAllWorld.SCHEDULE, CancelAllWorld.KEY, w.rain());
			verify(writer).cancelledPending(8004L, "all:" + CancelAllWorld.SCHEDULE);
			var ids = w.savedChanges.stream().map(WorkChange::getId).toList();
			verify(writer).assignmentChanged(7001L, ids.get(0), false);
			verify(writer).assignmentChanged(7002L, ids.get(1), false);
			verifyNoMoreInteractions(writer);
		}

		@Test
		@DisplayName("같은 요청 키 재요청은 알림 추가 없음")
		void replay() {
			var w = new CancelAllWorld().normal();
			w.service.setNotifications(writer);
			var request = w.rain();
			w.service.cancel(CancelAllWorld.EMPLOYER, CancelAllWorld.POSTING, CancelAllWorld.SCHEDULE, CancelAllWorld.KEY, request);
			clearInvocations(writer);
			w.service.cancel(CancelAllWorld.EMPLOYER, CancelAllWorld.POSTING, CancelAllWorld.SCHEDULE, CancelAllWorld.KEY, request);
			verifyNoInteractions(writer);
		}
	}

	@Nested
	@DisplayName("일정 조건 변경·날짜 모집 취소")
	class ScheduleChanges {
		private static final long EMPLOYER_ID = 10L, POSTING_ID = 1L, SCHEDULE_ID = 11L;
		private final MemberRepository members = mock(MemberRepository.class);
		private final JobPostingRepository postings = mock(JobPostingRepository.class);
		private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
		private final WorkScheduleRevisionRepository revisions = mock(WorkScheduleRevisionRepository.class);
		private final NotificationWriter writer = mock(NotificationWriter.class);
		private final Clock clock = Clock.fixed(Instant.parse("2026-11-25T03:04:05.123456789Z"), ZoneOffset.UTC);
		private WorkSchedule target;

		@BeforeEach
		void owned() {
			var employer = new Member("member-10", "hash", "가상 고용주", MemberRole.EMPLOYER);
			ReflectionTestUtils.setField(employer, "id", EMPLOYER_ID);
			given(members.findById(EMPLOYER_ID)).willReturn(Optional.of(employer));
			var day = JobPostingFixtures.schedule("2026-12-01", "2026-12-01T08:00", "2026-12-01T17:00", "2026-12-01T12:00", "2026-12-01T13:00");
			var posting = new JobPosting(employer, JobPostingFixtures.request("GMT+9", day));
			ReflectionTestUtils.setField(posting, "id", POSTING_ID);
			target = new WorkSchedule(posting, day);
			ReflectionTestUtils.setField(target, "id", SCHEDULE_ID);
			given(postings.findOwnedForUpdate(POSTING_ID, EMPLOYER_ID)).willReturn(Optional.of(posting));
			given(schedules.findByIdAndJobPosting_Id(SCHEDULE_ID, POSTING_ID)).willReturn(Optional.of(target));
			given(schedules.countOccupyingAssignments(SCHEDULE_ID)).willReturn(0L);
			given(revisions.save(any())).willAnswer(i -> i.getArgument(0));
		}

		private WorkScheduleUpdateService update() { var s = new WorkScheduleUpdateService(members, postings, schedules, revisions, clock); s.setNotifications(writer); return s; }
		private WorkScheduleCancelService cancel() { var s = new WorkScheduleCancelService(members, postings, schedules, clock); s.setNotifications(writer); return s; }

		@Test
		@DisplayName("일정 조건 변경: 새 버전으로 changed(일정, 2) 1회, 같은 조건 재저장은 알림 없음")
		void scheduleUpdate() {
			var same = new UpdateWorkScheduleRequest(1, java.time.LocalDate.parse("2026-12-01"), LocalDateTime.parse("2026-12-01T08:00"), LocalDateTime.parse("2026-12-01T17:00"), LocalDateTime.parse("2026-12-01T12:00"), LocalDateTime.parse("2026-12-01T13:00"));
			update().update(EMPLOYER_ID, POSTING_ID, SCHEDULE_ID, same);
			verifyNoInteractions(writer);
			var changed = new UpdateWorkScheduleRequest(1, java.time.LocalDate.parse("2026-12-02"), LocalDateTime.parse("2026-12-02T09:00"), LocalDateTime.parse("2026-12-02T18:00"), null, null);
			update().update(EMPLOYER_ID, POSTING_ID, SCHEDULE_ID, changed);
			verify(writer).changed(SCHEDULE_ID, 2);
			verifyNoMoreInteractions(writer);
			assertThat(target.getTermsVersion()).isEqualTo(2);
		}

		@Test
		@DisplayName("일정 조건 변경 실패(확정 근무 존재·버전 충돌)는 알림 없음")
		void scheduleUpdateFailures() {
			var changed = new UpdateWorkScheduleRequest(1, java.time.LocalDate.parse("2026-12-02"), LocalDateTime.parse("2026-12-02T09:00"), LocalDateTime.parse("2026-12-02T18:00"), null, null);
			given(schedules.countOccupyingAssignments(SCHEDULE_ID)).willReturn(1L);
			assertThatThrownBy(() -> update().update(EMPLOYER_ID, POSTING_ID, SCHEDULE_ID, changed)).isNotNull();
			given(schedules.countOccupyingAssignments(SCHEDULE_ID)).willReturn(0L);
			var stale = new UpdateWorkScheduleRequest(9, java.time.LocalDate.parse("2026-12-02"), LocalDateTime.parse("2026-12-02T09:00"), LocalDateTime.parse("2026-12-02T18:00"), null, null);
			assertThatThrownBy(() -> update().update(EMPLOYER_ID, POSTING_ID, SCHEDULE_ID, stale)).isNotNull();
			verifyNoInteractions(writer);
		}

		@Test
		@DisplayName("날짜 모집 취소: cancelledSchedule(일정, 버전) 1회, 이미 REMOVED 재요청은 알림 없음")
		void scheduleCancel() {
			cancel().cancel(EMPLOYER_ID, POSTING_ID, SCHEDULE_ID, new CancelWorkScheduleRequest(1));
			verify(writer).cancelledSchedule(SCHEDULE_ID, 1);
			clearInvocations(writer);
			cancel().cancel(EMPLOYER_ID, POSTING_ID, SCHEDULE_ID, new CancelWorkScheduleRequest(1));
			verifyNoInteractions(writer);
		}
	}

	@Nested
	@DisplayName("작업군 조건 변경")
	class WorkGroup {
		private final MemberRepository members = mock(MemberRepository.class);
		private final JobPostingRepository postings = mock(JobPostingRepository.class);
		private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
		private final WorkScheduleRevisionRepository revisions = mock(WorkScheduleRevisionRepository.class);
		private final NotificationWriter writer = mock(NotificationWriter.class);
		private WorkSchedule first, second, removed;

		@BeforeEach
		void owned() {
			var employer = new Member("member-10", "hash", "가상 고용주", MemberRole.EMPLOYER);
			ReflectionTestUtils.setField(employer, "id", 10L);
			var posting = new JobPosting(employer, JobPostingFixtures.request("GMT+9", JobPostingFixtures.defaultSchedule()));
			ReflectionTestUtils.setField(posting, "id", 1L);
			first = date(posting, 11L, "2026-12-10", 2); second = date(posting, 12L, "2026-12-11", 1); removed = date(posting, 13L, "2026-12-12", 4);
			ReflectionTestUtils.setField(removed, "status", WorkSchedule.Status.REMOVED);
			given(members.findById(10L)).willReturn(Optional.of(employer));
			given(postings.findOwnedForUpdate(1L, 10L)).willReturn(Optional.of(posting));
			given(schedules.findAllForWorkGroupUpdate(1L)).willAnswer(i -> new ArrayList<>(List.of(first, second, removed)));
			given(schedules.countOccupyingAssignments(anyLong())).willReturn(0L);
			given(revisions.existsByWorkSchedule_IdAndTermsVersion(anyLong(), anyInt())).willReturn(false);
			given(revisions.save(any())).willAnswer(i -> i.getArgument(0));
		}

		private static WorkSchedule date(JobPosting posting, long id, String day, int version) {
			var s = new WorkSchedule(posting, JobPostingFixtures.schedule(day, day + "T08:00", day + "T17:00", day + "T12:00", day + "T13:00"));
			ReflectionTestUtils.setField(s, "id", id); ReflectionTestUtils.setField(s, "termsVersion", version);
			return s;
		}

		private WorkGroupUpdateService service() {
			var s = new WorkGroupUpdateService(members, postings, schedules, revisions, Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC));
			s.setNotifications(writer);
			return s;
		}

		private static UpdateWorkGroupRequest request(String group) {
			return new UpdateWorkGroupRequest(group, Arrays.asList(new UpdateWorkGroupRequest.ExpectedSchedule(11L, 2), new UpdateWorkGroupRequest.ExpectedSchedule(12L, 1), new UpdateWorkGroupRequest.ExpectedSchedule(13L, 4)));
		}

		@Test
		@DisplayName("모집 중 날짜마다 새 버전으로 changed, 취소(REMOVED) 날짜는 없음, 같은 작업군 재저장은 알림 없음")
		void workGroup() {
			service().update(10L, 1L, request("OPEN_FIELD_HARVEST"));
			verifyNoInteractions(writer);
			service().update(10L, 1L, request("FACILITY_HARVEST"));
			verify(writer).changed(11L, 3);
			verify(writer).changed(12L, 2);
			verifyNoMoreInteractions(writer);
		}
	}

	@Nested
	@DisplayName("개인 근무 취소·조기 종료·완료")
	class Assignment {
		private static final long EMPLOYER = 10L, WORKER = 5L, ASSIGNMENT = 31L, CHANGE_ID = 77L;
		private final MemberRepository members = mock(MemberRepository.class);
		private final WorkAssignmentRepository assignments = mock(WorkAssignmentRepository.class);
		private final WorkChangeRepository changes = mock(WorkChangeRepository.class);
		private final ChangeStreamRepository streams = mock(ChangeStreamRepository.class);
		private final WorkChangeVersionRepository versions = mock(WorkChangeVersionRepository.class);
		private final NotificationWriter writer = mock(NotificationWriter.class);
		private WorkAssignment stored;

		@BeforeEach
		void owned() {
			given(members.findById(EMPLOYER)).willReturn(Optional.of(InsuranceFixtures.member(EMPLOYER, MemberRole.EMPLOYER)));
			given(assignments.findOwnership(ASSIGNMENT)).willReturn(Optional.of(new WorkAssignmentRepository.Ownership() {
				public long getWorkerId() { return WORKER; }
				public long getEmployerId() { return EMPLOYER; }
			}));
			given(streams.lockWorker(WORKER)).willReturn(Optional.of(InsuranceFixtures.stream(WORKER, 4)));
			stored = InsuranceFixtures.assignment(ASSIGNMENT);
			given(assignments.findByIdForUpdate(ASSIGNMENT)).willReturn(Optional.of(stored));
			given(changes.findForUpdate(ASSIGNMENT)).willReturn(Optional.empty());
			given(changes.saveAndFlush(any())).willAnswer(i -> { WorkChange c = i.getArgument(0); ReflectionTestUtils.setField(c, "id", CHANGE_ID); return c; });
		}

		private WorkChangeRecorder recorder(String now) {
			var r = new WorkChangeRecorder(members, assignments, changes, streams, versions, Clock.fixed(Instant.parse(now), ZoneOffset.UTC));
			r.setNotifications(writer);
			return r;
		}

		@Test
		@DisplayName("시작 전 개인 취소: 변경 저장 뒤 assignmentChanged(약정, 변경, false), 같은 내용 재요청은 알림 없음")
		void cancel() {
			recorder("2026-11-28T06:00:00Z").cancelBeforeStart(EMPLOYER, ASSIGNMENT, Reason.WEATHER, WeatherReason.RAIN, "비");
			var order = inOrder(changes, writer);
			order.verify(changes).saveAndFlush(any());
			order.verify(writer).assignmentChanged(ASSIGNMENT, CHANGE_ID, false);
			clearInvocations(writer);
			var t = LocalDateTime.parse("2026-11-28T06:00:00");
			given(changes.findForUpdate(ASSIGNMENT)).willReturn(Optional.of(InsuranceFixtures.change(CHANGE_ID, ASSIGNMENT, WorkChange.Type.CANCELLED, Reason.WEATHER, WeatherReason.RAIN, "비", t, t)));
			recorder("2026-11-28T07:00:00Z").cancelBeforeStart(EMPLOYER, ASSIGNMENT, Reason.WEATHER, WeatherReason.RAIN, "비");
			verifyNoInteractions(writer);
		}

		@Test
		@DisplayName("시작 시각 이후 취소 요청은 실패하고 알림 없음")
		void cancelAfterStart() {
			assertThatThrownBy(() -> recorder("2026-11-29T23:00:00Z").cancelBeforeStart(EMPLOYER, ASSIGNMENT, Reason.WEATHER, WeatherReason.RAIN, "비")).isNotNull();
			verifyNoInteractions(writer);
		}

		@Test
		@DisplayName("조기 종료: assignmentChanged(약정, 변경, true), 같은 내용 재요청은 알림 없음")
		void earlyEnd() {
			var actual = OffsetDateTime.parse("2026-11-30T12:00:00+09:00");
			recorder("2026-11-30T05:00:00Z").endWork(EMPLOYER, ASSIGNMENT, actual, Reason.WEATHER, WeatherReason.RAIN, "비");
			verify(writer).assignmentChanged(ASSIGNMENT, CHANGE_ID, true);
			clearInvocations(writer);
			given(changes.findForUpdate(ASSIGNMENT)).willReturn(Optional.of(InsuranceFixtures.change(CHANGE_ID, ASSIGNMENT, WorkChange.Type.EARLY_ENDED, Reason.WEATHER, WeatherReason.RAIN, "비", LocalDateTime.parse("2026-11-30T03:00:00"), LocalDateTime.parse("2026-11-30T05:00:00"))));
			recorder("2026-11-30T06:00:00Z").endWork(EMPLOYER, ASSIGNMENT, actual, Reason.WEATHER, WeatherReason.RAIN, "비");
			verifyNoInteractions(writer);
		}

		@Test
		@DisplayName("완료: completed(약정) 1회, 이미 완료된 재요청·종료 전 요청은 알림 없음")
		void completion() {
			WorkCompletionService service = new WorkCompletionService(members, assignments, changes,
				Clock.fixed(Instant.parse("2026-11-30T09:15:30Z"), ZoneOffset.UTC),
				mock(SalaryPaymentCreationService.class), mock(EntityManager.class));
			service.setNotifications(writer);
			WorkCompletionService early = new WorkCompletionService(members, assignments, changes,
				Clock.fixed(Instant.parse("2026-11-30T07:00:00Z"), ZoneOffset.UTC),
				mock(SalaryPaymentCreationService.class), mock(EntityManager.class));
			early.setNotifications(writer);
			assertThatThrownBy(() -> early.complete(EMPLOYER, ASSIGNMENT)).isNotNull();
			verifyNoInteractions(writer);
			service.complete(EMPLOYER, ASSIGNMENT);
			verify(writer).completed(ASSIGNMENT);
			clearInvocations(writer);
			service.complete(EMPLOYER, ASSIGNMENT);
			verifyNoInteractions(writer);
		}
	}

	@Nested
	@DisplayName("근로자 알림을 만들지 않는 경로 (정적 확인)")
	class NoWorkerNotification {
		@Test
		@DisplayName("지원 취소·조건 재확인 서비스에는 알림 작성기가 없음")
		void noWriterField() {
			for (Class<?> type : List.of(ApplicationWithdrawalService.class, ConditionConfirmationService.class))
				assertThat(Arrays.stream(type.getDeclaredFields()).<Class<?>>map(f -> f.getType()).toList()).as(type.getSimpleName()).doesNotContain(NotificationWriter.class);
		}

		@Test
		@DisplayName("사유 보완(reviseReason)은 알림을 호출하지 않음")
		void reviseReasonSource() throws Exception {
			var source = Files.readString(Path.of("src/main/java/com/wonday/farm/change/service/WorkChangeRecorder.java"));
			for (String method : List.of("public void reviseReason(")) {
				int start = source.indexOf(method);
				assertThat(start).as(method).isPositive();
				int next = source.indexOf("\n\tpublic ", start + method.length());
				var body = source.substring(start, next < 0 ? source.length() : next);
				assertThat(body).as(method).doesNotContain("notifications.");
			}
		}

		@Test
		@DisplayName("본인 지원 접수는 근로자 수신 알림을 만들지 않음(고용주 APPLICATION_RECEIVED만)")
		void applyIsEmployerOnly() {
			var events = new ArrayList<String>();
			var jdbc = new FakeJdbc(events);
			var entities = mock(EntityManager.class);
			new NotificationWriter(jdbc, Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC), entities).applied(9001L);
			assertThat(jdbc.calls.getFirst().args()).startsWith("EMPLOYER");
			assertThat(normalized(jdbc.calls.getFirst().sql())).contains("select p.employer_id,");
		}
	}

	@Nested
	@DisplayName("NotificationWriter 근로자 경로: 수신자·사건 키·flush·근무일")
	class Writer {
		private final List<String> events = new ArrayList<>();
		private final FakeJdbc jdbc = new FakeJdbc(events);
		private final EntityManager entities = mock(EntityManager.class);
		private final LocalDateTime now = LocalDateTime.parse("2026-12-01T01:02:03.456789");
		private NotificationWriter writer;

		@BeforeEach
		void create() {
			doAnswer(i -> { events.add("flush"); return null; }).when(entities).flush();
			writer = new NotificationWriter(jdbc, Clock.fixed(Instant.parse("2026-12-01T01:02:03.456789123Z"), ZoneOffset.UTC), entities);
		}

		private void insert(int index, String key, String kind, long app) {
			var insert = jdbc.of("update").get(index);
			var sql = normalized(insert.sql());
			assertThat(sql).contains(" select app.worker_id,?,?,?,app.id,p.id,s.id,p.title,null,coalesce(a.agreed_work_date,s.work_date),?");
			assertThat(sql).contains("left join work_assignment a on a.application_id=app.id").contains("where app.id=?").endsWith("on duplicate key update id=farm_notification.id");
			assertThat(insert.args()).containsExactly("WORKER", key, kind, now, app);
		}

		@Test
		@DisplayName("선정: selected:<약정> 키, SELECTED, 근로자 본인 수신·이름 없음, flush 먼저")
		void selected() {
			writer.selected(501L, 7001L);
			assertThat(events).containsExactly("flush", "update");
			insert(0, "selected:7001", "SELECTED", 501L);
		}

		@Test
		@DisplayName("조건 변경: 현재 회차 PENDING만 조회해 terms:<일정>:<버전>:<지원> 키로 각각 1건")
		void changed() {
			jdbc.ids = call -> List.of(8004L, 8006L);
			writer.changed(201L, 3);
			var query = jdbc.of("queryForList").getFirst();
			assertThat(normalized(query.sql())).contains("where work_schedule_id=? and is_current=1 and status='pending'");
			assertThat(query.args()).containsExactly(201L);
			insert(0, "terms:201:3:8004", "TERMS_CHANGED", 8004L);
			insert(1, "terms:201:3:8006", "TERMS_CHANGED", 8006L);
		}

		@Test
		@DisplayName("모집 마감·날짜 모집 취소·대기자 취소 키")
		void closeAndCancel() {
			writer.closed(8004L, 55L);
			insert(0, "closed:55:8004", "NOT_SELECTED", 8004L);
			jdbc.ids = call -> List.of(8004L);
			writer.cancelledSchedule(201L, 2);
			assertThat(normalized(jdbc.of("queryForList").getFirst().sql())).contains("is_current=1 and status='pending'");
			insert(1, "cancel:schedule:201:2:8004", "WORK_CANCELLED", 8004L);
			writer.cancelledPending(8004L, "all:201");
			insert(2, "cancel:all:201:8004", "WORK_CANCELLED", 8004L);
		}

		@Test
		@DisplayName("개인 취소·조기 종료·완료: 약정의 지원 ID로 1건, 변경 ID·약정 ID 키")
		void assignment() {
			jdbc.ids = call -> List.of(901L);
			writer.assignmentChanged(31L, 77L, false);
			writer.assignmentChanged(31L, 78L, true);
			writer.completed(31L);
			assertThat(jdbc.of("queryForList")).allSatisfy(c -> {
				assertThat(normalized(c.sql())).isEqualTo("select application_id from work_assignment where id=?");
				assertThat(c.args()).containsExactly(31L);
			});
			insert(0, "change:77", "WORK_CANCELLED", 901L);
			insert(1, "change:78", "EARLY_ENDED", 901L);
			insert(2, "completed:31", "COMPLETED", 901L);
		}

		@Test
		@DisplayName("근로자 알림 SQL은 연락처·이력서·사유 컬럼을 읽지 않음")
		void minimal() {
			jdbc.ids = call -> List.of(901L);
			writer.selected(1L, 2L); writer.changed(1L, 1); writer.closed(1L, 1L); writer.assignmentChanged(1L, 1L, false); writer.completed(1L);
			for (var call : jdbc.of("update"))
				for (String forbidden : List.of("phone", "resume", "summary", "experience", "reason", "login_id", "email", "account", "resident", "worker.name"))
					assertThat(normalized(call.sql())).as(forbidden).doesNotContain(forbidden);
		}
	}
}
