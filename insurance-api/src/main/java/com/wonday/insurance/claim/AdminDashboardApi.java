package com.wonday.insurance.claim;

import com.wonday.insurance.member.MemberPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/dashboard")
@RequiredArgsConstructor
class AdminDashboardApi {
	private final AdminDashboardQueryService dashboard;
	@GetMapping
	ResponseEntity<AdminDashboardView.State> get(@AuthenticationPrincipal MemberPrincipal admin,@RequestParam(defaultValue="7") String days) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(dashboard.get(admin.memberId(),days));
	}
	@ExceptionHandler(AdminDashboardQueryException.class)
	ResponseEntity<Error> invalidQuery(AdminDashboardQueryException error) {
		return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(new Error("INVALID_DASHBOARD_QUERY",error.getMessage()));
	}
	record Error(String code,String message) {}
}
