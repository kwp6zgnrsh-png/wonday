package com.wonday.farm.work.service;

import static com.wonday.farm.work.testsupport.SelectionFixtures.APPLICATION;
import static com.wonday.farm.work.testsupport.SelectionFixtures.EMPLOYER;
import static com.wonday.farm.work.testsupport.SelectionFixtures.NOW;
import static com.wonday.farm.work.testsupport.SelectionFixtures.NOW_UTC;
import static com.wonday.farm.work.testsupport.SelectionFixtures.POSTING;
import static com.wonday.farm.work.testsupport.SelectionFixtures.SCHEDULE;
import static com.wonday.farm.work.testsupport.SelectionFixtures.WORKER;
import static com.wonday.farm.work.testsupport.SelectionFixtures.application;
import static com.wonday.farm.work.testsupport.SelectionFixtures.assignment;
import static com.wonday.farm.work.testsupport.SelectionFixtures.clock;
import static com.wonday.farm.work.testsupport.SelectionFixtures.member;
import static com.wonday.farm.work.testsupport.SelectionFixtures.posting;
import static com.wonday.farm.work.testsupport.SelectionFixtures.schedule;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.LocalDateTime;
import java.util.Optional;

import com.wonday.farm.application.entity.ApplicationConditionAcknowledgement;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.application.repository.ApplicationConditionAcknowledgementRepository;
import com.wonday.farm.application.repository.JobApplicationRepository;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.change.repository.WorkChangeRepository;
import com.wonday.farm.job.entity.JobPosting;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.work.dto.TermsVersionRequest;
import com.wonday.farm.work.entity.WorkAssignment;
import com.wonday.farm.work.exception.WorkSelectionException;
import com.wonday.farm.work.repository.WorkSelectionRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;

// WORK-02 선정과 작업군. 실제 WorkSelectionService·SelectionTerms·엔티티, 저장소는 mock, 시계는 고정.
// mock은 실제 INSERT 컬럼 값·잠금·롤백을 증명하지 않는다. 약정 객체에 복사된 값과 응답만 확인한다.
@DisplayName("선정·약정의 작업군 (저장소 mock·고정 Clock)")
class WorkSelectionWorkGroupTest {
	private final MemberRepository members = mock(MemberRepository.class);
	private final JobPostingRepository postings = mock(JobPostingRepository.class);
	private final WorkScheduleRepository schedules = mock(WorkScheduleRepository.class);
	private final JobApplicationRepository applications = mock(JobApplicationRepository.class);
	private final ApplicationConditionAcknowledgementRepository acknowledgements = mock(ApplicationConditionAcknowledgementRepository.class);
	private final WorkSelectionRepository assignments = mock(WorkSelectionRepository.class);
	private final WorkChangeRepository changes = mock(WorkChangeRepository.class);
	private final WorkSelectionService service =
		new WorkSelectionService(members, postings, schedules, applications, acknowledgements, assignments, changes, clock(NOW));
	private JobPosting posting;
	private WorkSchedule schedule;
	private JobApplication application;

	private WorkSelectionService.Result select(int version) {
		return service.select(EMPLOYER, POSTING, SCHEDULE, APPLICATION, new TermsVersionRequest(version));
	}
	private static void code(ThrowingCallable call, String code) {
		assertThatThrownBy(call).isInstanceOfSatisfying(WorkSelectionException.class, e -> {
			assertThat(e.status().value()).isEqualTo(409);
			assertThat(e.code()).isEqualTo(code);
		});
	}

	@BeforeEach
	void ready() {
		posting = posting(2);
		schedule = schedule(posting, WorkSchedule.Status.OPEN, 3);
		application = application(3, "PENDING", true);
		given(members.findById(EMPLOYER)).willReturn(Optional.of(member(EMPLOYER, MemberRole.EMPLOYER)));
		given(members.findById(WORKER)).willReturn(Optional.of(member(WORKER, MemberRole.WORKER)));
		given(postings.findOwnedForUpdate(POSTING, EMPLOYER)).willReturn(Optional.of(posting));
		given(schedules.findByIdAndJobPosting_Id(SCHEDULE, POSTING)).willReturn(Optional.of(schedule));
		given(applications.findScopedForUpdate(APPLICATION, SCHEDULE)).willReturn(Optional.of(application));
		given(assignments.findByApplicationForUpdate(APPLICATION)).willReturn(Optional.empty());
		given(schedules.countOccupyingAssignments(SCHEDULE)).willReturn(0L);
		given(applications.findBlockingAssignment(WORKER, SCHEDULE)).willReturn(Optional.empty());
		given(acknowledgements.findByApplicationIdAndTermsVersion(anyLong(), anyInt())).willReturn(Optional.empty());
		given(assignments.saveAndFlush(any())).willAnswer(call -> {
			WorkAssignment saved = call.getArgument(0);
			ReflectionTestUtils.setField(saved, "id", 7001L);
			return saved;
		});
	}

	@Nested
	@DisplayName("신규 선정")
	class NewSelection {
		@ParameterizedTest(name = "[{0}]")
		@NullSource
		@ValueSource(strings = {"", "open_field_harvest", "UNKNOWN"})
		@DisplayName("작업군 없는(또는 허용값 외) 기존 공고 → 409 WORK_GROUP_INCOMPLETE, 지원 상태·약정 저장 변화 없음")
		void incomplete(String value) {
			ReflectionTestUtils.setField(posting, "workGroupId", value);
			code(() -> select(3), "WORK_GROUP_INCOMPLETE");
			assertThat(application.getStatus()).isEqualTo("PENDING");
			verify(assignments, never()).saveAndFlush(any());
		}

		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {"OPEN_FIELD_HARVEST", "FACILITY_PESTICIDE_SPRAYING"})
		@DisplayName("작업군이 있는 공고의 신규 확정: 약정에 같은 값 복사, 응답 agreedWorkGroupId 반환")
		void copiesGroup(String value) {
			ReflectionTestUtils.setField(posting, "workGroupId", value);
			var result = select(3);

			var saved = org.mockito.ArgumentCaptor.forClass(WorkAssignment.class);
			verify(assignments).saveAndFlush(saved.capture());
			assertThat(saved.getValue().getAgreedWorkGroupId()).isEqualTo(value);
			assertThat(saved.getValue().getConfirmedAtUtc()).isEqualTo(NOW_UTC);
			assertThat(result.body().agreedWorkGroupId()).isEqualTo(value);
		}

		@Test
		@DisplayName("확정 이후 공고 객체의 작업군이 바뀌어도 약정 값은 그대로")
		void agreedValueIsKept() {
			select(3);
			var saved = org.mockito.ArgumentCaptor.forClass(WorkAssignment.class);
			verify(assignments).saveAndFlush(saved.capture());
			posting.updateWorkGroup("FACILITY_HARVEST");
			assertThat(saved.getValue().getAgreedWorkGroupId()).isEqualTo("OPEN_FIELD_HARVEST");
		}

		@Test
		@DisplayName("작업군 변경으로 버전이 올라간 뒤 이전 버전만 확인한 지원자 → CONDITION_RECONFIRMATION_REQUIRED, 최신 재확인 후 선정")
		void reconfirmationRequired() {
			ReflectionTestUtils.setField(schedule, "termsVersion", 4);
			code(() -> select(4), "CONDITION_RECONFIRMATION_REQUIRED");
			verify(assignments, never()).saveAndFlush(any());

			var ack = new ApplicationConditionAcknowledgement(APPLICATION, 4, LocalDateTime.parse("2026-11-27T01:00:00"), "{\"termsVersion\":4}");
			given(acknowledgements.findByApplicationIdAndTermsVersion(APPLICATION, 4)).willReturn(Optional.of(ack));
			assertThat(select(4).body().agreedWorkGroupId()).isEqualTo("OPEN_FIELD_HARVEST");
			assertThat(application.getAppliedTermsVersion()).isEqualTo(3);
		}
	}

	@Nested
	@DisplayName("기존 확정 결과 재요청")
	class Existing {
		@Test
		@DisplayName("약정 작업군 null·공고 작업군 null이어도 정상 재요청은 기존 결과(agreedWorkGroupId=null) 반환")
		void legacyNullReturnsExisting() {
			var existing = assignment(7999L, schedule, LocalDateTime.parse("2026-11-28T06:00:00"));
			ReflectionTestUtils.setField(existing, "agreedWorkGroupId", null);
			ReflectionTestUtils.setField(posting, "workGroupId", null);
			ReflectionTestUtils.setField(application, "status", "SELECTED");
			given(assignments.findByApplicationForUpdate(APPLICATION)).willReturn(Optional.of(existing));
			given(changes.findForUpdate(7999L)).willReturn(Optional.empty());

			var result = select(3);
			assertThat(result.replayed()).isTrue();
			assertThat(result.body().assignmentId()).isEqualTo(7999L);
			assertThat(result.body().agreedWorkGroupId()).isNull();
			verify(assignments, never()).saveAndFlush(any());
		}

		@Test
		@DisplayName("기존 약정 값은 현재 공고 값으로 바꿔 반환하지 않음")
		void existingUsesStoredValue() {
			var existing = assignment(7999L, schedule, LocalDateTime.parse("2026-11-28T06:00:00"));
			posting.updateWorkGroup("FACILITY_HARVEST");
			ReflectionTestUtils.setField(application, "status", "SELECTED");
			given(assignments.findByApplicationForUpdate(APPLICATION)).willReturn(Optional.of(existing));
			given(changes.findForUpdate(7999L)).willReturn(Optional.empty());
			assertThat(select(3).body().agreedWorkGroupId()).isEqualTo("OPEN_FIELD_HARVEST");
		}

		@Test
		@DisplayName("취소된 약정의 선정 재요청은 작업군과 무관하게 기존 정책대로 WORK_ASSIGNMENT_CANCELLED")
		void cancelledPolicyKept() {
			var existing = assignment(7999L, schedule, LocalDateTime.parse("2026-11-28T06:00:00"));
			ReflectionTestUtils.setField(existing, "agreedWorkGroupId", null);
			ReflectionTestUtils.setField(posting, "workGroupId", null);
			ReflectionTestUtils.setField(application, "status", "SELECTED");
			var change = mock(WorkChange.class);
			given(change.getChangeType()).willReturn(WorkChange.Type.CANCELLED);
			given(assignments.findByApplicationForUpdate(APPLICATION)).willReturn(Optional.of(existing));
			given(changes.findForUpdate(7999L)).willReturn(Optional.of(change));
			code(() -> select(3), "WORK_ASSIGNMENT_CANCELLED");
		}
	}

	@Nested
	@DisplayName("조건 재확인 스냅샷")
	class Snapshot {
		@Test
		@DisplayName("SelectionTerms.snapshot JSON에 workGroupId 포함(값·기존 null 모두 키 존재)")
		void includesWorkGroup() {
			var mapper = JsonMapper.builder().build();
			var json = mapper.readTree(SelectionTerms.snapshot(schedule, mapper));
			assertThat(json.get("workGroupId").asString()).isEqualTo("OPEN_FIELD_HARVEST");
			assertThat(json.get("termsVersion").asInt()).isEqualTo(3);

			ReflectionTestUtils.setField(posting, "workGroupId", null);
			var legacy = mapper.readTree(SelectionTerms.snapshot(schedule, mapper));
			assertThat(legacy.has("workGroupId")).isTrue();
			assertThat(legacy.get("workGroupId").isNull()).isTrue();
		}
	}
}
