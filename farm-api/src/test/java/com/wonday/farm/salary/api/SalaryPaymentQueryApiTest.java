package com.wonday.farm.salary.payment.api;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.OffsetDateTime;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.salary.payment.dto.SalaryPaymentResponse;
import com.wonday.farm.salary.payment.entity.SalaryPayment.Status;
import com.wonday.farm.salary.payment.exception.SalaryPaymentQueryErrorHandler;
import com.wonday.farm.salary.payment.service.SalaryPaymentQueryService;

/* kwp6zgnrsh */
@DisplayName("급여 지급 상태 조회 API 단위 테스트")
class SalaryPaymentQueryApiTest {

	private static final long ASSIGNMENT_ID = 31L;

	private static final String URL = "/api/work-assignments/{assignmentId}/salary-payment";

	private final SalaryPaymentQueryService queries = mock(SalaryPaymentQueryService.class);

	private MockMvc mvc;

	@BeforeEach
	void setUp() {
		SecurityContextHolder.clearContext();

		mvc = MockMvcBuilders.standaloneSetup(new SalaryPaymentQueryApi(queries))
			.setControllerAdvice(new SalaryPaymentQueryErrorHandler())
			.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
			.build();

		signIn(MemberRole.EMPLOYER);

		when(queries.findMine(anyLong(), eq(ASSIGNMENT_ID))).thenReturn(response(Status.PAID));
	}

	@AfterEach
	void cleanUp() {
		SecurityContextHolder.clearContext();
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("고용주와 근로자의 세션 회원 ID로 지급 상태를 조회한다")
	void queriesUsingSessionMemberId(MemberRole role) throws Exception {
		long memberId = signIn(role);

		mvc.perform(get(URL, ASSIGNMENT_ID).accept(MediaType.APPLICATION_JSON))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.paymentId").value(100))
			.andExpect(jsonPath("$.workAssignmentId").value(31))
			.andExpect(jsonPath("$.amount").value(120000))
			.andExpect(jsonPath("$.currency").value("KRW"))
			.andExpect(jsonPath("$.status").value("PAID"))
			.andExpect(jsonPath("$.workCompletedAt").value("2026-12-07T12:00:00+09:00"))
			.andExpect(jsonPath("$.paidAt").value("2026-12-07T12:01:00+09:00"));

		verify(queries).findMine(memberId, ASSIGNMENT_ID);
	}

	@Test
	@DisplayName("계좌·동의·선점·내부 오류 정보는 응답하지 않는다")
	void excludesInternalPaymentInformation() throws Exception {
		mvc.perform(get(URL, ASSIGNMENT_ID))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.employerAccountRef").doesNotExist())
			.andExpect(jsonPath("$.workerAccountRef").doesNotExist())
			.andExpect(jsonPath("$.employerGrantRef").doesNotExist())
			.andExpect(jsonPath("$.workerGrantRef").doesNotExist())
			.andExpect(jsonPath("$.leaseToken").doesNotExist())
			.andExpect(jsonPath("$.lastErrorCode").doesNotExist());
	}

	@Test
	@DisplayName("READY 지급 건은 지급 완료 시각 없이 반환한다")
	void queriesReadyPayment() throws Exception {
		when(queries.findMine(10L, ASSIGNMENT_ID)).thenReturn(response(Status.READY));

		mvc.perform(get(URL, ASSIGNMENT_ID))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("READY"))
			.andExpect(jsonPath("$.requestedAt").doesNotExist())
			.andExpect(jsonPath("$.paidAt").doesNotExist());
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "+31", "12 3", "0x1f", "31.0", "1e2", "9223372036854775808"})
	@DisplayName("잘못된 근로배정 ID는 서비스 호출 전에 400으로 거절한다")
	void rejectsInvalidAssignmentId(String assignmentId) throws Exception {
		mvc.perform(get(URL, assignmentId))
			.andExpect(status().isBadRequest())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.code").value("INVALID_REQUEST"));

		verifyNoInteractions(queries);
	}

	@Test
	@DisplayName("로그인 사용자가 없으면 401로 거절한다")
	void rejectsAnonymousRequest() throws Exception {
		SecurityContextHolder.clearContext();

		mvc.perform(get(URL, ASSIGNMENT_ID))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

		verifyNoInteractions(queries);
	}

	@Test
	@DisplayName("타인 소유 또는 없는 지급 건은 공통 404 응답으로 반환한다")
	void returnsNotFound() throws Exception {
		when(queries.findMine(10L, ASSIGNMENT_ID)).thenThrow(
			new ResponseStatusException(HttpStatus.NOT_FOUND, "조회 가능한 급여 지급 건이 없습니다."));

		mvc.perform(get(URL, ASSIGNMENT_ID))
			.andExpect(status().isNotFound())
			.andExpect(header().string("Cache-Control", "no-store"))
			.andExpect(jsonPath("$.code").value("SALARY_PAYMENT_NOT_FOUND"));
	}

	@Test
	@DisplayName("지원하지 않는 응답 형식은 406과 캐시 금지로 반환한다")
	void rejectsUnsupportedAccept() throws Exception {
		mvc.perform(get(URL, ASSIGNMENT_ID).accept(MediaType.APPLICATION_XML))
			.andExpect(status().isNotAcceptable())
			.andExpect(header().string("Cache-Control", "no-store"));
	}

	private long signIn(MemberRole role) {
		long memberId = role == MemberRole.EMPLOYER ? 10L : 5L;

		FarmPrincipal principal = mock(FarmPrincipal.class);
		when(principal.memberId()).thenReturn(memberId);
		when(principal.role()).thenReturn(role);

		SecurityContextHolder.getContext()
			.setAuthentication(new UsernamePasswordAuthenticationToken(principal, null, List.of()));

		return memberId;
	}

	private static SalaryPaymentResponse response(Status status) {
		return new SalaryPaymentResponse(100L, ASSIGNMENT_ID, 120_000L, "KRW", status,
			OffsetDateTime.parse("2026-12-07T12:00:00+09:00"),
			status == Status.READY ? null : OffsetDateTime.parse("2026-12-07T12:00:01+09:00"),
			status == Status.PAID ? OffsetDateTime.parse("2026-12-07T12:01:00+09:00") : null);
	}
}