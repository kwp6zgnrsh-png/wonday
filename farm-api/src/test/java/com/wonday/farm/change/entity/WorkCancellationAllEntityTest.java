package com.wonday.farm.change.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Modifier;
import java.time.LocalDateTime;
import java.util.Arrays;

import com.wonday.farm.application.dto.MyApplicationResponses;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.work.dto.WorkApplicantResponses;
import com.wonday.farm.work.testsupport.SelectionFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

// 엔티티 메서드와 성공 기록 엔티티 선언, 기존 응답 DTO 호환 생성자. DB 제약(CHECK·UNIQUE)은 실행하지 않는다.
@DisplayName("CHANGE-05 엔티티·응답 호환 (지원 미선정·일정 마감·성공 기록)")
class WorkCancellationAllEntityTest {
	@Test
	@DisplayName("rejectForWorkCancellation: 현재 회차 PENDING만 NOT_SELECTED + WORK_CANCELLED")
	void rejectPending() {
		var app = SelectionFixtures.application(3, "PENDING", true);
		assertThat(app.getNotSelectedReasonCode()).isNull();
		app.rejectForWorkCancellation();
		assertThat(app.getStatus()).isEqualTo("NOT_SELECTED");
		assertThat(app.getNotSelectedReasonCode()).isEqualTo("WORK_CANCELLED");
		assertThat(app.isCurrent()).isTrue();
		assertThat(app.getApplicationRound()).isEqualTo(2);
	}

	@ParameterizedTest
	@ValueSource(strings = {"SELECTED", "NOT_SELECTED", "CANCELLED"})
	@DisplayName("rejectForWorkCancellation: PENDING 외 상태·과거 회차는 거절하고 값 유지")
	void rejectOthers(String status) {
		var app = SelectionFixtures.application(3, status, true);
		assertThatThrownBy(app::rejectForWorkCancellation).isInstanceOf(IllegalStateException.class);
		assertThat(app.getStatus()).isEqualTo(status);
		assertThat(app.getNotSelectedReasonCode()).isNull();
		var past = SelectionFixtures.application(3, "PENDING", false);
		assertThatThrownBy(past::rejectForWorkCancellation).isInstanceOf(IllegalStateException.class);
		assertThat(past.getStatus()).isEqualTo("PENDING");
	}

	@ParameterizedTest
	@EnumSource(value = WorkSchedule.Status.class, names = {"OPEN", "PAUSED", "CLOSED"})
	@DisplayName("closeForWorkCancellation: OPEN·PAUSED·CLOSED → CLOSED, 조건 버전·모집 취소 정보 유지")
	void closeAllowed(WorkSchedule.Status status) {
		var schedule = SelectionFixtures.schedule(SelectionFixtures.posting(4), status, 5);
		var before = ReflectionTestUtils.getField(schedule, "cancelledAt");
		schedule.closeForWorkCancellation();
		assertThat(schedule.getStatus()).isEqualTo(WorkSchedule.Status.CLOSED);
		assertThat(schedule.getTermsVersion()).isEqualTo(5);
		assertThat(ReflectionTestUtils.getField(schedule, "cancelledAt")).isEqualTo(before);
		assertThat(schedule.getPlannedStartAt()).isEqualTo(LocalDateTime.parse("2026-12-10T09:00"));
	}

	@Test
	@DisplayName("closeForWorkCancellation: REMOVED 등 그 밖의 상태는 거절하고 유지")
	void closeRejected() {
		for (var status : WorkSchedule.Status.values()) {
			if (status == WorkSchedule.Status.OPEN || status == WorkSchedule.Status.PAUSED || status == WorkSchedule.Status.CLOSED) continue;
			var schedule = SelectionFixtures.schedule(SelectionFixtures.posting(4), status, 5);
			assertThatThrownBy(schedule::closeForWorkCancellation).as(status.name()).isInstanceOf(IllegalStateException.class);
			assertThat(schedule.getStatus()).isEqualTo(status);
		}
	}

	@Test
	@DisplayName("성공 기록 엔티티: 불변(@Immutable)·모든 컬럼 updatable=false·공개 변경 메서드 없음, 응답 본문 LONGTEXT")
	void receiptImmutable() throws Exception {
		assertThat(WorkCancellationReceipt.class.getAnnotation(org.hibernate.annotations.Immutable.class)).isNotNull();
		for (var field : WorkCancellationReceipt.class.getDeclaredFields()) {
			if (Modifier.isStatic(field.getModifiers()) || field.getName().equals("id")) continue;
			var column = field.getAnnotation(jakarta.persistence.Column.class);
			assertThat(column).as(field.getName()).isNotNull();
			assertThat(column.updatable()).as(field.getName()).isFalse();
			assertThat(column.nullable()).as(field.getName()).isFalse();
		}
		assertThat(WorkCancellationReceipt.class.getDeclaredField("responsePayload").getAnnotation(jakarta.persistence.Column.class)
			.columnDefinition()).isEqualTo("LONGTEXT");
		assertThat(Arrays.stream(WorkCancellationReceipt.class.getMethods())
			.filter(m -> m.getDeclaringClass() == WorkCancellationReceipt.class && !m.getName().startsWith("get")).map(m -> m.getName()))
			.isEmpty();
		var receipt = new WorkCancellationReceipt(10, "k", 101, 201, "f", "{}", LocalDateTime.parse("2026-12-05T03:04:05.123456"));
		assertThat(receipt.getCreatedAtUtc()).isEqualTo(LocalDateTime.parse("2026-12-05T03:04:05.123456"));
	}

	@Test
	@DisplayName("APP-04·WORK-01 응답: 기존 생성자는 notSelectedReasonCode null, 새 생성자는 값 전달")
	void responseCompatibility() {
		var myItem = new MyApplicationResponses.Item(1, 1, true, 101, "t", 201, null, null, null, "UTC", "NOT_SELECTED", "NOT_SELECTED",
			null, null, null, 3, 3, "SAME", null);
		assertThat(myItem.notSelectedReasonCode()).isNull();
		var myItem2 = new MyApplicationResponses.Item(1, 1, true, 101, "t", 201, null, null, null, "UTC", "NOT_SELECTED", "NOT_SELECTED",
			null, null, null, 3, 3, "SAME", null, "WORK_CANCELLED");
		assertThat(myItem2.notSelectedReasonCode()).isEqualTo("WORK_CANCELLED");
		var applicant = new WorkApplicantResponses.Item(1, 11, "n", "010-****-1234", "OK", 1, "NOT_SELECTED", null, null, "UTC", 3, 3,
			"SAME", false, null, "NOT_SELECTED", null);
		assertThat(applicant.notSelectedReasonCode()).isNull();
		var applicant2 = new WorkApplicantResponses.Item(1, 11, "n", "010-****-1234", "OK", 1, "NOT_SELECTED", null, null, "UTC", 3, 3,
			"SAME", false, null, "NOT_SELECTED", null, "WORK_CANCELLED");
		assertThat(applicant2.notSelectedReasonCode()).isEqualTo("WORK_CANCELLED");
	}
}
