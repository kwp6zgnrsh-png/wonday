package com.wonday.insurance.contract;

import com.wonday.insurance.member.MemberPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/contracts")
@RequiredArgsConstructor
class AdminContractApi {
	private final AdminContractQueryService contracts;
	@GetMapping
	ResponseEntity<AdminContractView.Page<AdminContractView.Summary>> list(@AuthenticationPrincipal MemberPrincipal admin,
		@RequestParam(required=false) String name, @RequestParam(required=false) Long memberId, @RequestParam(required=false) Long contractId,
		@RequestParam(required=false) String status, @RequestParam(required=false) Long beforeId, @RequestParam(defaultValue="20") int limit) {
		return response(contracts.list(admin.memberId(),name,memberId,contractId,status,beforeId,limit));
	}
	@GetMapping("/{contractId}")
	ResponseEntity<AdminContractView.Detail> detail(@AuthenticationPrincipal MemberPrincipal admin,@PathVariable String contractId) {
		return response(contracts.detail(admin.memberId(),contractId));
	}
	private static <T> ResponseEntity<T> response(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }
}
