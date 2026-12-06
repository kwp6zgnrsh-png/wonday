package com.wonday.insurance.claim;

import com.wonday.insurance.member.MemberPrincipal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/claims")
@RequiredArgsConstructor
class AdminClaimApi {
	private final AdminClaimQueryService claims;
	private final ClaimWeatherStationService stations;
	private final AdminClaimRejectionService rejection;
	private final AdminClaimReviewService review;
	private final AdminClaimApprovalService approvals;

	@PostMapping(value = "/{claimId}/approve", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<Void> approve(@AuthenticationPrincipal MemberPrincipal admin, @PathVariable String claimId,
		@Valid @RequestBody ApproveRequest request) {
		approvals.approve(admin.memberId(), claimId, request.reason(), request.expectedUpdatedAt(),
			request.assessmentId(), request.payoutBandId(), request.expectedAmount(), request.expectedRuleVersion());

		return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
	}

	record ApproveRequest(@NotBlank @Size(max = 1000) String reason,
						  @jakarta.validation.constraints.NotNull java.time.OffsetDateTime expectedUpdatedAt,
						  @jakarta.validation.constraints.Positive long assessmentId,
						  @jakarta.validation.constraints.Positive long payoutBandId,
						  @jakarta.validation.constraints.Positive long expectedAmount,
						  @NotBlank @Size(max = 64) String expectedRuleVersion) {
	}

	@PostMapping("/{claimId}/hold")
	ResponseEntity<Void> hold(@AuthenticationPrincipal MemberPrincipal admin, @PathVariable String claimId,
		@Valid @RequestBody ReviewRequest request) {
		review.hold(admin.memberId(), claimId, request.reason(), request.expectedUpdatedAt());
		return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
	}

	@PostMapping("/{claimId}/resume")
	ResponseEntity<Void> resume(@AuthenticationPrincipal MemberPrincipal admin, @PathVariable String claimId,
		@Valid @RequestBody ReviewRequest request) {
		review.resume(admin.memberId(), claimId, request.reason(), request.expectedUpdatedAt());
		return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
	}

	record ReviewRequest(@NotBlank @Size(max = 1000) String reason,
						 @jakarta.validation.constraints.NotNull java.time.OffsetDateTime expectedUpdatedAt) {
	}

	@PostMapping("/{claimId}/reject")
	ResponseEntity<Void> reject(@AuthenticationPrincipal MemberPrincipal admin, @PathVariable String claimId,
		@Valid @RequestBody RejectRequest request) {
		rejection.reject(admin.memberId(), claimId, request.reason(), request.expectedUpdatedAt());
		return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
	}

	record RejectRequest(@NotBlank @Size(max = 1000) String reason,
						 @jakarta.validation.constraints.NotNull java.time.OffsetDateTime expectedUpdatedAt) {
	}

	@GetMapping("/{claimId}/weather-station")
	ResponseEntity<ClaimWeatherStationService.State> station(@AuthenticationPrincipal MemberPrincipal admin,
		@PathVariable String claimId) {
		return response(stations.get(admin.memberId(), claimId));
	}

	@PostMapping("/{claimId}/weather-station")
	ResponseEntity<ClaimWeatherStationView> selectStation(@AuthenticationPrincipal MemberPrincipal admin,
		@PathVariable String claimId) {
		return response(stations.select(admin.memberId(), claimId));
	}

	@GetMapping
	ResponseEntity<AdminClaimView.Page<AdminClaimView.Summary>> list(@AuthenticationPrincipal MemberPrincipal admin,
		@RequestParam(required = false) String status, @RequestParam(required = false) Long memberId,
		@RequestParam(required = false) Long contractId, @RequestParam(required = false) Long beforeId,
		@RequestParam(defaultValue = "20") int limit) {
		return response(claims.list(admin.memberId(), status, memberId, contractId, beforeId, limit));
	}

	@GetMapping("/{claimId}")
	ResponseEntity<AdminClaimView.Detail> detail(@AuthenticationPrincipal MemberPrincipal admin,
		@PathVariable String claimId) {
		return response(claims.detail(admin.memberId(), claimId));
	}

	@GetMapping("/{claimId}/history")
	ResponseEntity<AdminClaimView.Page<AdminClaimView.History>> history(@AuthenticationPrincipal MemberPrincipal admin,
		@PathVariable String claimId, @RequestParam(required = false) Long beforeId,
		@RequestParam(defaultValue = "20") int limit) {
		return response(claims.history(admin.memberId(), claimId, beforeId, limit));
	}

	private static <T> ResponseEntity<T> response(T body) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
	}
}
