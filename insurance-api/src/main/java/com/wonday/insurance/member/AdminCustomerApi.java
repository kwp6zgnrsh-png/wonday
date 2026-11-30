package com.wonday.insurance.member;

import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/customers")
@RequiredArgsConstructor
class AdminCustomerApi {
	private final AdminCustomerQueryService customers;
	@GetMapping
	ResponseEntity<AdminCustomerView.Page<AdminCustomerView.Customer>> list(@AuthenticationPrincipal MemberPrincipal admin,
		@RequestParam(required=false) String name, @RequestParam(required=false) Long memberId,
		@RequestParam(required=false) Long beforeId, @RequestParam(defaultValue="20") int limit) {
		return response(customers.list(admin.memberId(),name,memberId,beforeId,limit));
	}
	@GetMapping("/{memberId}")
	ResponseEntity<AdminCustomerView.Detail> detail(@AuthenticationPrincipal MemberPrincipal admin, @PathVariable String memberId) {
		return response(customers.detail(admin.memberId(),memberId));
	}
	@GetMapping("/{memberId}/contracts")
	ResponseEntity<AdminCustomerView.Page<AdminCustomerView.Contract>> contracts(@AuthenticationPrincipal MemberPrincipal admin,
		@PathVariable String memberId, @RequestParam(required=false) Long beforeId, @RequestParam(defaultValue="20") int limit) {
		return response(customers.contracts(admin.memberId(),memberId,beforeId,limit));
	}
	private static <T> ResponseEntity<T> response(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }
}
