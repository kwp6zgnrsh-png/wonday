package com.wonday.farm.salary.payment.api;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.salary.payment.dto.SalaryPaymentResponse;
import com.wonday.farm.salary.payment.service.SalaryPaymentQueryService;

/* kwp6zgnrsh */
@RestController
@RequestMapping("/api/work-assignments")
public class SalaryPaymentQueryApi {

	private final SalaryPaymentQueryService queries;

	public SalaryPaymentQueryApi(SalaryPaymentQueryService queries) {
		this.queries = queries;
	}

	@GetMapping("/{assignmentId}/salary-payment")
	public ResponseEntity<SalaryPaymentResponse> find(@AuthenticationPrincipal FarmPrincipal principal,
		@PathVariable("assignmentId") String assignmentId) {
		if (principal == null || principal.memberId() <= 0) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "농업 로그인이 필요합니다.");
		}

		if (principal.role() != MemberRole.EMPLOYER && principal.role() != MemberRole.WORKER) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "고용주와 근로자만 급여 지급 상태를 조회할 수 있습니다.");
		}

		long parsedId = parseAssignmentId(assignmentId);

		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(queries.findMine(principal.memberId(), parsedId));
	}

	private long parseAssignmentId(String value) {
		if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
			throw invalidId();
		}

		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw invalidId();
		}
	}

	private ResponseStatusException invalidId() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "근로배정 ID는 양수인 10진수 long으로 입력해 주세요.");
	}
}