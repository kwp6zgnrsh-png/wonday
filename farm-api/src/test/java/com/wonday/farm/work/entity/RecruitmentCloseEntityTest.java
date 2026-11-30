package com.wonday.farm.work.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.job.repository.JobPostingRepository;
import com.wonday.farm.job.repository.WorkScheduleRepository;
import com.wonday.farm.work.repository.RecruitmentCloseReceiptRepository;
import com.wonday.farm.work.repository.RecruitmentCloseRequestLockRepository;
import com.wonday.farm.work.repository.RecruitmentCloseTargetsRepository;
import com.wonday.farm.work.service.RecruitmentCloseService;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import jakarta.persistence.Column;
import jakarta.persistence.LockModeType;
import org.hibernate.annotations.Immutable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 엔티티 메서드·어노테이션·V15 문자열의 정적 확인이다. 실제 DB 적용·CHECK·FK·UNIQUE·잠금 동작은 검증하지 않는다.
@DisplayName("WORK-05 엔티티 상태 전환 · 저장소/트랜잭션 선언 · V15 정적")
class RecruitmentCloseEntityTest {
	private static final LocalDateTime NOW = LocalDateTime.parse("2026-12-05T03:04:05.123456");

	private static JobApplication app(String status, boolean current) {
		var app = SelectionFixtures.application(3, status, current);
		return app;
	}
	private static WorkSchedule schedule(WorkSchedule.Status status) {
		return SelectionFixtures.schedule(SelectionFixtures.posting(4), status, 3);
	}

	@Test
	@DisplayName("rejectForRecruitmentClose: 현재 PENDING만 NOT_SELECTED·RECRUITMENT_CLOSED·이력 ID, 회차·지원 시각·버전 유지")
	void rejectPending() {
		var app = app("PENDING", true);
		var applied = app.getAppliedAtUtc();
		app.rejectForRecruitmentClose(901);
		assertThat(app.getStatus()).isEqualTo("NOT_SELECTED");
		assertThat(app.getNotSelectedReasonCode()).isEqualTo("RECRUITMENT_CLOSED");
		assertThat(app.getRecruitmentClosureId()).isEqualTo(901L);
		assertThat(app.isCurrent()).isTrue();
		assertThat(app.getApplicationRound()).isEqualTo(2);
		assertThat(app.getAppliedTermsVersion()).isEqualTo(3);
		assertThat(app.getAppliedAtUtc()).isEqualTo(applied);
		// 이후 과거 회차로 넘어가도 연결 유지
		app.retireForReapplication();
		assertThat(app.getRecruitmentClosureId()).isEqualTo(901L);
		assertThat(app.getNotSelectedReasonCode()).isEqualTo("RECRUITMENT_CLOSED");
	}

	@Test
	@DisplayName("rejectForRecruitmentClose 거절: SELECTED·NOT_SELECTED·과거 회차·이력 ID 0/음수, 상태 유지")
	void rejectGuards() {
		for (String status : List.of("SELECTED", "NOT_SELECTED")) {
			var app = app(status, true);
			assertThatThrownBy(() -> app.rejectForRecruitmentClose(901)).as(status).isInstanceOf(IllegalStateException.class);
			assertThat(app.getStatus()).isEqualTo(status);
			assertThat(app.getRecruitmentClosureId()).isNull();
		}
		var past = app("PENDING", false);
		assertThatThrownBy(() -> past.rejectForRecruitmentClose(901)).isInstanceOf(IllegalStateException.class);
		assertThat(past.getStatus()).isEqualTo("PENDING");
		for (long id : new long[] {0, -1}) {
			var app = app("PENDING", true);
			assertThatThrownBy(() -> app.rejectForRecruitmentClose(id)).isInstanceOf(IllegalStateException.class);
			assertThat(app.getStatus()).isEqualTo("PENDING");
			assertThat(app.getNotSelectedReasonCode()).isNull();
		}
	}

	@ParameterizedTest
	@EnumSource(value = WorkSchedule.Status.class, names = {"OPEN", "PAUSED"})
	@DisplayName("closeRecruitment: OPEN·PAUSED → CLOSED·현재 마감 ID, 조건 버전·모집 취소 시각·근무일 유지")
	void closeRecruitment(WorkSchedule.Status status) {
		var schedule = schedule(status);
		var start = schedule.getPlannedStartAt();
		schedule.closeRecruitment(901);
		assertThat(schedule.getStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
		assertThat(schedule.getRecruitmentClosureId()).isEqualTo(901L);
		assertThat(schedule.getTermsVersion()).isEqualTo(3);
		assertThat(schedule.getCancelledAt()).isNull();
		assertThat(schedule.getPlannedStartAt()).isEqualTo(start);
	}

	@Test
	@DisplayName("closeRecruitment 거절: CLOSED·REMOVED·이력 ID 0/음수, 상태·연결 유지")
	void closeGuards() {
		for (var status : List.of(WorkSchedule.Status.CLOSED, WorkSchedule.Status.REMOVED)) {
			var schedule = schedule(status);
			assertThatThrownBy(() -> schedule.closeRecruitment(901)).as(status.name()).isInstanceOf(IllegalStateException.class);
			assertThat(schedule.getStatus()).isEqualTo(status);
			assertThat(schedule.getRecruitmentClosureId()).isNull();
		}
		var schedule = schedule(WorkSchedule.Status.OPEN);
		assertThatThrownBy(() -> schedule.closeRecruitment(0)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> schedule.closeRecruitment(-5)).isInstanceOf(IllegalStateException.class);
		assertThat(schedule.getStatus()).isEqualTo(WorkSchedule.Status.OPEN);
	}

	@Test
	@DisplayName("전체 작업 취소(closeForWorkCancellation)·모집 취소(cancelRecruitment)는 현재 일반 마감 연결만 해제, 지원의 이력 연결은 유지")
	void unlinkOnCancelAllAndRecruitmentCancel() {
		var app = app("PENDING", true);
		var schedule = schedule(WorkSchedule.Status.OPEN);
		schedule.closeRecruitment(901);
		app.rejectForRecruitmentClose(901);
		schedule.closeForWorkCancellation();
		assertThat(schedule.getStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
		assertThat(schedule.getRecruitmentClosureId()).isNull();
		assertThat(schedule.getTermsVersion()).isEqualTo(3);
		assertThat(app.getRecruitmentClosureId()).isEqualTo(901L);

		var second = schedule(WorkSchedule.Status.OPEN);
		second.closeRecruitment(902);
		second.cancelRecruitment(NOW);
		assertThat(second.getStatus()).isEqualTo(WorkSchedule.Status.REMOVED);
		assertThat(second.getRecruitmentClosureId()).isNull();
		assertThat(second.getCancelledAt()).isEqualTo(NOW);
		// 이미 REMOVED이면 두 번째 호출은 무시(기존 동작)
		second.cancelRecruitment(NOW.plusDays(1));
		assertThat(second.getCancelledAt()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("RecruitmentClosure 생성: 값 보관, 이전 상태 OPEN·PAUSED만, ID·시각·집계 검사")
	void closureConstructor() {
		var closure = new RecruitmentClosure(10, 101, 201, WorkSchedule.Status.PAUSED, NOW, 2, 1);
		assertThat(closure.getId()).isNull();
		assertThat(closure.getEmployerId()).isEqualTo(10);
		assertThat(closure.getJobPostingId()).isEqualTo(101);
		assertThat(closure.getWorkScheduleId()).isEqualTo(201);
		assertThat(closure.getPreviousStatus()).isEqualTo(WorkSchedule.Status.PAUSED);
		assertThat(closure.getClosedAtUtc()).isEqualTo(NOW);
		assertThat(closure.getConfirmedCount()).isEqualTo(2);
		assertThat(closure.getNotSelectedCount()).isEqualTo(1);
		assertThat(new RecruitmentClosure(10, 101, 201, WorkSchedule.Status.OPEN, NOW, 0, 0).getPreviousStatus()).isEqualTo(WorkSchedule.Status.OPEN);
		List<Runnable> invalid = List.of(
			() -> new RecruitmentClosure(0, 101, 201, WorkSchedule.Status.OPEN, NOW, 0, 0),
			() -> new RecruitmentClosure(10, 0, 201, WorkSchedule.Status.OPEN, NOW, 0, 0),
			() -> new RecruitmentClosure(10, 101, -1, WorkSchedule.Status.OPEN, NOW, 0, 0),
			() -> new RecruitmentClosure(10, 101, 201, WorkSchedule.Status.CLOSED, NOW, 0, 0),
			() -> new RecruitmentClosure(10, 101, 201, WorkSchedule.Status.REMOVED, NOW, 0, 0),
			() -> new RecruitmentClosure(10, 101, 201, null, NOW, 0, 0),
			() -> new RecruitmentClosure(10, 101, 201, WorkSchedule.Status.OPEN, null, 0, 0),
			() -> new RecruitmentClosure(10, 101, 201, WorkSchedule.Status.OPEN, NOW, -1, 0),
			() -> new RecruitmentClosure(10, 101, 201, WorkSchedule.Status.OPEN, NOW, 0, -1));
		for (int i = 0; i < invalid.size(); i++) {
			var call = invalid.get(i);
			assertThatThrownBy(call::run).as("case " + i).isInstanceOf(IllegalArgumentException.class);
		}
	}

	@Test
	@DisplayName("마감 이력·성공 기록: @Immutable, 모든 컬럼 updatable=false, 공개 변경 메서드 없음, 자동 만료 필드 없음")
	void immutableDeclarations() {
		for (Class<?> type : List.of(RecruitmentClosure.class, RecruitmentCloseReceipt.class)) {
			assertThat(type.isAnnotationPresent(Immutable.class)).as(type.getSimpleName()).isTrue();
			for (Field field : type.getDeclaredFields()) {
				if (Modifier.isStatic(field.getModifiers()) || field.getName().equals("id")) continue;
				var column = field.getAnnotation(Column.class);
				assertThat(column).as(type.getSimpleName() + "." + field.getName()).isNotNull();
				assertThat(column.updatable()).as(type.getSimpleName() + "." + field.getName()).isFalse();
			}
			assertThat(Arrays.stream(type.getDeclaredMethods()).filter(m -> Modifier.isPublic(m.getModifiers()))
				.map(Method::getName).filter(n -> !n.startsWith("get") && !n.startsWith("is")))
				.as(type.getSimpleName()).isEmpty();
			assertThat(Arrays.stream(type.getDeclaredFields()).map(Field::getName))
				.noneMatch(n -> n.toLowerCase().contains("expire") || n.toLowerCase().contains("ttl"));
		}
	}

	@Test
	@DisplayName("성공 기록 생성자: 고용주·키·공고·일정·이력 ID(null 허용)·지문·응답·시각 보관")
	void receiptConstructor() {
		var receipt = new RecruitmentCloseReceipt(10, "k", 101, 201, null, "f", "{}", NOW);
		assertThat(receipt.getEmployerId()).isEqualTo(10);
		assertThat(receipt.getRequestKey()).isEqualTo("k");
		assertThat(receipt.getJobPostingId()).isEqualTo(101);
		assertThat(receipt.getWorkScheduleId()).isEqualTo(201);
		assertThat(receipt.getClosureId()).isNull();
		assertThat(receipt.getRequestFingerprint()).isEqualTo("f");
		assertThat(receipt.getResponsePayload()).isEqualTo("{}");
		assertThat(receipt.getCreatedAtUtc()).isEqualTo(NOW);
	}

	@Test
	@DisplayName("WorkSchedule 공개 변경 메서드: closeRecruitment 추가, 기존 메서드 유지")
	void scheduleMutators() {
		var names = Arrays.stream(WorkSchedule.class.getDeclaredMethods()).filter(m -> Modifier.isPublic(m.getModifiers()))
			.map(Method::getName).filter(n -> !n.startsWith("get") && !n.startsWith("is") && !n.equals("hasSameConditions")).toList();
		assertThat(names).containsExactlyInAnyOrder("updateConditions", "closeRecruitment", "closeForWorkCancellation", "cancelRecruitment");
	}

	private static Method method(Class<?> type, String name) {
		return Arrays.stream(type.getMethods()).filter(m -> m.getName().equals(name)).findFirst().orElseThrow();
	}

	@Test
	@DisplayName("명단 저장소: 잠금 조회는 PESSIMISTIC_WRITE·ID 정렬, 사전 조회용은 잠금 없음, 현재 회차·소유자 조건")
	void targetsRepository() {
		for (String name : List.of("findCurrentForUpdate", "findAssignmentsForUpdate", "findChangesForUpdate")) {
			assertThat(method(RecruitmentCloseTargetsRepository.class, name).getAnnotation(Lock.class).value()).as(name).isEqualTo(LockModeType.PESSIMISTIC_WRITE);
		}
		for (String name : List.of("findOwnedSchedule", "findCurrent", "findAssignments", "findChanges")) {
			assertThat(method(RecruitmentCloseTargetsRepository.class, name).getAnnotation(Lock.class)).as(name).isNull();
		}
		var current = method(RecruitmentCloseTargetsRepository.class, "findCurrentForUpdate").getAnnotation(Query.class).value();
		assertThat(current).contains("app.current = true", "app.workScheduleId = :scheduleId", "order by app.id");
		assertThat(method(RecruitmentCloseTargetsRepository.class, "findCurrent").getAnnotation(Query.class).value()).isEqualTo(current);
		assertThat(method(RecruitmentCloseTargetsRepository.class, "findAssignmentsForUpdate").getAnnotation(Query.class).value()).contains("order by assignment.id");
		assertThat(method(RecruitmentCloseTargetsRepository.class, "findChangesForUpdate").getAnnotation(Query.class).value()).contains("order by change.assignmentId");
		assertThat(method(RecruitmentCloseTargetsRepository.class, "findOwnedSchedule").getAnnotation(Query.class).value())
			.contains("posting.employer.id = :employerId", "posting.id = :postingId", "schedule.id = :scheduleId");
	}

	@Test
	@DisplayName("요청 잠금·공고·일정 저장소 잠금 선언, 성공 기록은 고용주·키 조회")
	void lockRepositories() throws Exception {
		assertThat(method(RecruitmentCloseRequestLockRepository.class, "lockEmployer").getAnnotation(Lock.class).value()).isEqualTo(LockModeType.PESSIMISTIC_WRITE);
		assertThat(method(RecruitmentCloseRequestLockRepository.class, "ensureExists").getAnnotation(Query.class).value())
			.contains("insert into recruitment_close_request_lock", "on duplicate key update");
		assertThat(JobPostingRepository.class.getMethod("findOwnedForUpdate", long.class, long.class).getAnnotation(Lock.class).value()).isEqualTo(LockModeType.PESSIMISTIC_WRITE);
		assertThat(WorkScheduleRepository.class.getMethod("findByIdAndJobPosting_Id", long.class, long.class).getAnnotation(Lock.class).value()).isEqualTo(LockModeType.PESSIMISTIC_WRITE);
		assertThat(RecruitmentCloseReceiptRepository.class.getMethod("findByEmployerIdAndRequestKey", long.class, String.class)).isNotNull();
	}

	@Test
	@DisplayName("서비스 트랜잭션: 사전 조회 readOnly·REPEATABLE_READ, 마감은 쓰기·READ_COMMITTED 한 트랜잭션")
	void transactions() throws Exception {
		var preview = RecruitmentCloseService.class.getMethod("preview", long.class, long.class, long.class).getAnnotation(Transactional.class);
		assertThat(preview.readOnly()).isTrue();
		assertThat(preview.isolation()).isEqualTo(Isolation.REPEATABLE_READ);
		var close = Arrays.stream(RecruitmentCloseService.class.getMethods()).filter(m -> m.getName().equals("close")).findFirst().orElseThrow()
			.getAnnotation(Transactional.class);
		assertThat(close.readOnly()).isFalse();
		assertThat(close.isolation()).isEqualTo(Isolation.READ_COMMITTED);
		assertThat(close.propagation()).isEqualTo(org.springframework.transaction.annotation.Propagation.REQUIRED);
	}

	@Test
	@DisplayName("V15 정적: 이력·잠금·성공 기록 테이블, 고용주·키 UNIQUE, 일정·지원 연결 열, RECRUITMENT_CLOSED CHECK, 기존 데이터 추측 이력 없음")
	void v15Static() throws Exception {
		String sql = Files.readString(Path.of("src/main/resources/db/migration/V15__add_recruitment_closures.sql"), StandardCharsets.UTF_8);
		assertThat(sql).contains("CREATE TABLE recruitment_closure", "CREATE TABLE recruitment_close_request_lock",
			"CREATE TABLE recruitment_close_receipt", "UNIQUE KEY uq_recruitment_close_employer_key (employer_id, request_key)",
			"ALTER TABLE work_schedule", "ADD COLUMN recruitment_closure_id BIGINT NULL", "BINARY 'RECRUITMENT_CLOSED'",
			"BINARY 'WORK_CANCELLED'", "closed_at_utc DATETIME(6) NOT NULL", "CHECK (BINARY previous_status IN (BINARY 'OPEN', BINARY 'PAUSED'))");
		assertThat(sql.toUpperCase()).doesNotContain("INSERT INTO", "UPDATE APPLICATION", "UPDATE WORK_SCHEDULE", "DELETE FROM", "DROP TABLE");
		assertThat(Files.exists(Path.of("src/main/resources/db/migration/V15__add_recruitment_closures.sql"))).isTrue();
	}

	@Test
	@DisplayName("엔티티 매핑: 지원·일정의 recruitment_closure_id 열")
	void mapping() throws Exception {
		assertThat(JobApplication.class.getDeclaredField("recruitmentClosureId").getAnnotation(Column.class).name()).isEqualTo("recruitment_closure_id");
		assertThat(WorkSchedule.class.getDeclaredField("recruitmentClosureId").getAnnotation(Column.class).name()).isEqualTo("recruitment_closure_id");
		var app = app("PENDING", true);
		ReflectionTestUtils.setField(app, "recruitmentClosureId", null);
		assertThat(app.getRecruitmentClosureId()).isNull();
	}
}
