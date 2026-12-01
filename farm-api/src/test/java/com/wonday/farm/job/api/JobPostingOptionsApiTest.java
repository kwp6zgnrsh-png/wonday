package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Optional;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;

// 2026-12-01 farm-job-create 검증(검증자 작성). 컨트롤러를 직접 호출한다(Spring 컨텍스트·DB 없음).
// 실제 경로 매칭, Security 401/403, 프록시(/api/farm → /api) 동작은 검증하지 않는다(통합 검증 대상).
@DisplayName("공고 등록 선택지 API(JobPostingOptionsApi)")
class JobPostingOptionsApiTest {
	private final MemberRepository members = mock(MemberRepository.class);
	private final AgriculturalCodeCatalog catalog = new AgriculturalCodeCatalog();
	private final JobPostingOptionsApi api = new JobPostingOptionsApi(catalog, members);

	@Test
	@DisplayName("DB의 최신 역할이 고용주면 200·no-store와 서버 원본 품목·작업형태 선택지를 그대로 반환")
	void employerGetsCatalogOptionsWithNoStore() {
		given(members.findById(42L)).willReturn(Optional.of(member(MemberRole.EMPLOYER)));

		var response = api.options(principal(42L));

		assertThat(response.getStatusCode().value()).isEqualTo(200);
		assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().crops()).isEqualTo(catalog.cropOptions()).hasSize(242);
		assertThat(response.getBody().workTypes()).isEqualTo(catalog.workTypeOptions()).hasSize(75);
		verify(members).findById(42L);
		verifyNoMoreInteractions(members);
	}

	@Test
	@DisplayName("세션 주체가 고용주여도 DB의 현재 역할이 근로자면 거절(로그인 당시 권한을 그대로 믿지 않음)")
	void currentWorkerRoleIsRejected() {
		given(members.findById(42L)).willReturn(Optional.of(member(MemberRole.WORKER)));

		assertThatThrownBy(() -> api.options(principal(42L))).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	@DisplayName("세션 회원이 DB에 없으면 거절")
	void missingMemberIsRejected() {
		given(members.findById(42L)).willReturn(Optional.empty());

		assertThatThrownBy(() -> api.options(principal(42L))).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	@DisplayName("DB 역할 값이 허용 코드가 아니면(memberRole 비어 있음) 거절")
	void unknownStoredRoleIsRejected() {
		Member member = mock(Member.class);
		given(member.memberRole()).willReturn(Optional.empty());
		given(members.findById(42L)).willReturn(Optional.of(member));

		assertThatThrownBy(() -> api.options(principal(42L))).isInstanceOf(AccessDeniedException.class);
	}

	@Test
	@DisplayName("조회 대상은 세션 회원 ID뿐: GET /api/job-postings/options, JSON UTF-8, 인자는 인증 주체 하나")
	void mappingHasOnlyThePrincipal() throws Exception {
		Method options = JobPostingOptionsApi.class.getMethod("options", FarmPrincipal.class);

		assertThat(options.getParameterCount()).isEqualTo(1);
		assertThat(options.getParameters()[0].isAnnotationPresent(AuthenticationPrincipal.class)).isTrue();
		GetMapping mapping = options.getAnnotation(GetMapping.class);
		assertThat(mapping.value()).containsExactly("/api/job-postings/options");
		assertThat(mapping.produces()).containsExactly("application/json;charset=UTF-8");
		verifyNoInteractions(members);
	}

	@Test
	@DisplayName("응답 형식은 crops·workTypes 두 목록뿐이며 각 항목은 code·name만 가진다")
	void responseShape() {
		assertThat(Arrays.stream(JobPostingOptionsApi.Options.class.getRecordComponents()).map(RecordComponent::getName))
			.containsExactly("crops", "workTypes");
		assertThat(Arrays.stream(AgriculturalCodeCatalog.CodeOption.class.getRecordComponents()).map(RecordComponent::getName))
			.containsExactly("code", "name");
	}

	private static Member member(MemberRole role) {
		return new Member("verifier-" + role.name().toLowerCase(), "{noop}not-used", "가상 회원", role);
	}

	private static FarmPrincipal principal(long memberId) {
		FarmPrincipal principal = mock(FarmPrincipal.class);
		given(principal.memberId()).willReturn(memberId);
		return principal;
	}
}
