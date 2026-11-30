package com.wonday.farm.demo.recruitmentclose;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.lang.reflect.Modifier;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.wonday.farm.demo.cancelall.DemoWorkCancellationAllFixtureService;
import com.wonday.farm.demo.cancelall.DemoWorkCancellationAllFixtureService.FixtureCase;
import com.wonday.farm.demo.cancelall.DemoWorkCancellationAllFixtureService.FixtureResponse;
import com.wonday.farm.demo.cancelall.DemoWorkCancellationAllFixtureService.MutationResponse;
import com.wonday.farm.work.exception.RecruitmentCloseException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Profile;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

// 기존 CHANGE-05 생성기는 mock. 새 어댑터의 검증·라벨·위임만 확인한다. 실제 DB 준비·생성기 내부 동작은 이 클래스의 범위가 아니다.
@DisplayName("WORK-05 farm-demo 시연 준비 어댑터")
class DemoRecruitmentCloseFixtureServiceTest {
	private static final long EMPLOYER = 900_010L;
	private DemoWorkCancellationAllFixtureService base;
	private DemoRecruitmentCloseFixtureService service;

	@BeforeEach
	void setUp() {
		base = mock(DemoWorkCancellationAllFixtureService.class);
		service = new DemoRecruitmentCloseFixtureService(base);
	}
	private static FixtureCase item(String scenario, long schedule, int day) {
		return new FixtureCase(scenario, "CHANGE-05 라벨 " + scenario, schedule, LocalDate.parse("2026-12-01").plusDays(day), "OPEN");
	}
	private static List<FixtureCase> five() {
		return new ArrayList<>(List.of(item("NORMAL", 700_201, 1), item("TARGET_CHANGED", 700_202, 2), item("EMPTY", 700_203, 3),
			item("ALL_CANCELLED", 700_204, 4), item("STARTED", 700_205, 0)));
	}
	private void unavailable(FixtureResponse prepared) {
		given(base.prepare(EMPLOYER)).willReturn(prepared);
		assertThatThrownBy(() -> service.prepare(EMPLOYER)).isInstanceOfSatisfying(RecruitmentCloseException.class,
			e -> assertThat(e.code()).isEqualTo("SERVICE_UNAVAILABLE"));
	}

	@Test
	@DisplayName("정상 준비: 다섯 사례 순서·일정 ID·근무일·상태 유지, 라벨은 WORK-05 안내로 교체, created·공고 ID 전달")
	void prepare() {
		given(base.prepare(EMPLOYER)).willReturn(new FixtureResponse(true, 700_101L, five()));
		var r = service.prepare(EMPLOYER);
		assertThat(r.created()).isTrue();
		assertThat(r.jobPostingId()).isEqualTo(700_101L);
		assertThat(r.cases()).extracting(DemoRecruitmentCloseFixtureService.FixtureCase::scenario)
			.containsExactly("NORMAL", "TARGET_CHANGED", "EMPTY", "ALL_CANCELLED", "STARTED");
		assertThat(r.cases()).extracting(DemoRecruitmentCloseFixtureService.FixtureCase::label).containsExactly(
			"기본 마감 · 확정 2명 유지·대기 1명 미선정", "명단 변경 409 · 대기자 추가·새 선정", "지원·확정 없음 · 0명 마감",
			"전원 이미 취소 · 기존 취소 보존", "시작 이후 마감 · 확정 1명 유지");
		assertThat(r.cases()).extracting(DemoRecruitmentCloseFixtureService.FixtureCase::label).noneMatch(l -> l.contains("CHANGE-05"));
		assertThat(r.cases()).extracting(DemoRecruitmentCloseFixtureService.FixtureCase::workScheduleId)
			.containsExactly(700_201L, 700_202L, 700_203L, 700_204L, 700_205L);
		assertThat(r.cases().get(4).workDate()).isEqualTo(LocalDate.parse("2026-12-01"));
		assertThat(r.cases()).allSatisfy(c -> assertThat(c.recruitmentStatus()).isEqualTo("OPEN"));
		verify(base).prepare(EMPLOYER);
		verifyNoMoreInteractions(base);
	}

	@Test
	@DisplayName("거절(503): null 응답·공고 ID 0·사례 null·4개·6개·중복·알 수 없는 사례·null 항목·일정 ID 0·근무일 null")
	void invalidPreparations() {
		unavailable(null);
		unavailable(new FixtureResponse(true, 0, five()));
		unavailable(new FixtureResponse(true, 700_101L, null));
		var four = five(); four.remove(4);
		unavailable(new FixtureResponse(true, 700_101L, four));
		var six = five(); six.add(item("NORMAL", 700_206, 5));
		unavailable(new FixtureResponse(true, 700_101L, six));
		var dup = five(); dup.set(4, item("NORMAL", 700_205, 0));
		unavailable(new FixtureResponse(true, 700_101L, dup));
		var unknown = five(); unknown.set(4, item("REOPENED", 700_205, 0));
		unavailable(new FixtureResponse(true, 700_101L, unknown));
		var nullItem = five(); nullItem.set(2, null);
		unavailable(new FixtureResponse(true, 700_101L, nullItem));
		var zeroId = five(); zeroId.set(1, item("TARGET_CHANGED", 0, 2));
		unavailable(new FixtureResponse(true, 700_101L, zeroId));
		var noDate = five(); noDate.set(3, new FixtureCase("ALL_CANCELLED", "x", 700_204, null, "OPEN"));
		unavailable(new FixtureResponse(true, 700_101L, noDate));
		var lower = five(); lower.set(0, item("normal", 700_201, 1));
		unavailable(new FixtureResponse(true, 700_101L, lower));
	}

	@Test
	@DisplayName("기존 생성기 예외는 그대로 전파(성공으로 바꾸지 않음), 자동 재준비 없음")
	void propagates() {
		var failure = new IllegalStateException("x");
		given(base.prepare(EMPLOYER)).willThrow(failure);
		assertThatThrownBy(() -> service.prepare(EMPLOYER)).isSameAs(failure);
		verify(base).prepare(EMPLOYER);
		verifyNoMoreInteractions(base);
	}

	@Test
	@DisplayName("명단 변경은 기존 소유자 검사·변경 기능에 같은 인자로 위임(대기자 추가 false·새 선정 true), 결과 그대로 반환")
	void changeRoster() {
		var pending = new MutationResponse(true, 700_101L, 700_202L, 800_001L, "PENDING", null);
		var selected = new MutationResponse(true, 700_101L, 700_202L, 800_002L, "SELECTED", 910_002L);
		given(base.changeRoster(EMPLOYER, 700_101L, 700_202L, false)).willReturn(pending);
		given(base.changeRoster(EMPLOYER, 700_101L, 700_202L, true)).willReturn(selected);
		assertThat(service.changeRoster(EMPLOYER, 700_101L, 700_202L, false)).isSameAs(pending);
		assertThat(service.changeRoster(EMPLOYER, 700_101L, 700_202L, true)).isSameAs(selected);
		verify(base).changeRoster(EMPLOYER, 700_101L, 700_202L, false);
		verify(base).changeRoster(EMPLOYER, 700_101L, 700_202L, true);
		verifyNoMoreInteractions(base);
	}

	@Test
	@DisplayName("준비 어댑터는 일반 마감 서비스·저장소를 의존하지 않음(준비가 마감을 자동 실행하지 않음), farm-demo 전용·쓰기 트랜잭션")
	void declarations() throws Exception {
		var ctor = DemoRecruitmentCloseFixtureService.class.getConstructors();
		assertThat(ctor).hasSize(1);
		assertThat(ctor[0].getParameterTypes()).containsExactly(DemoWorkCancellationAllFixtureService.class);
		assertThat(Arrays.stream(DemoRecruitmentCloseFixtureService.class.getDeclaredFields())
			.filter(f -> !Modifier.isStatic(f.getModifiers())).map(f -> f.getType().getName()).toList())
			.containsExactly(DemoWorkCancellationAllFixtureService.class.getName());
		for (Class<?> type : List.of(DemoRecruitmentCloseFixtureService.class, DemoRecruitmentCloseQueryService.class,
				DemoRecruitmentCloseApi.class, DemoRecruitmentCloseErrorHandler.class, DemoRecruitmentCloseRepository.class)) {
			assertThat(type.getAnnotation(Profile.class).value()).as(type.getSimpleName()).containsExactly("farm-demo");
		}
		for (String name : List.of("prepare", "changeRoster")) {
			var tx = Arrays.stream(DemoRecruitmentCloseFixtureService.class.getMethods()).filter(m -> m.getName().equals(name))
				.findFirst().orElseThrow().getAnnotation(Transactional.class);
			assertThat(tx.readOnly()).as(name).isFalse();
			assertThat(tx.isolation()).as(name).isEqualTo(Isolation.READ_COMMITTED);
		}
		var find = DemoRecruitmentCloseQueryService.class.getMethod("find", long.class, long.class, long.class).getAnnotation(Transactional.class);
		assertThat(find.readOnly()).isTrue();
		assertThat(find.isolation()).isEqualTo(Isolation.REPEATABLE_READ);
	}
}
