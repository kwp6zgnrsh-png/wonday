package com.wonday.insurance.assessment;

import java.util.Enumeration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.wonday.insurance.member.MemberPrincipal;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@RestController
@RequestMapping(value = "/api/admin", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
@ConditionalOnProperty(name = "insurance.assessment.enabled", havingValue = "true")
class WeatherAssessmentAdminApi {

	private final WeatherAssessmentRequestFacade requests;
	private final WeatherAssessmentJobQueryService queries;
	private final WeatherAssessmentCancellationService cancellations;

	@PostMapping("/claims/{claimId}/assessment-requests")
	ResponseEntity<WeatherAssessmentJobResponse> create(@AuthenticationPrincipal MemberPrincipal admin,
		@PathVariable String claimId, HttpServletRequest httpRequest) {
		WeatherAssessmentRequestService.Creation creation = requests.create(admin.memberId(), positiveClaimId(claimId),
			requestId(httpRequest));

		HttpStatus status = creation.created() ? HttpStatus.ACCEPTED : HttpStatus.OK;

		return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(creation.response());
	}

	@GetMapping("/assessment-requests/{requestId}")
	ResponseEntity<WeatherAssessmentJobResponse> find(@AuthenticationPrincipal MemberPrincipal admin,
		@PathVariable String requestId) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queries.find(admin.memberId(), requestId));
	}

	@PostMapping(value = "/assessment-requests/{requestId}/cancel", consumes = MediaType.APPLICATION_JSON_VALUE)
	ResponseEntity<WeatherAssessmentJobResponse> cancel(@AuthenticationPrincipal MemberPrincipal admin,
		@PathVariable String requestId, @Valid @RequestBody WeatherAssessmentCancellationRequest request) {
		WeatherAssessmentJobResponse response = cancellations.cancel(admin.memberId(), requestId, request.reason());

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}

	private long positiveClaimId(String value) {
		if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
			throw invalidClaimId();
		}

		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw invalidClaimId();
		}
	}

	private String requestId(HttpServletRequest request) {
		Enumeration<String> values = request.getHeaders("Idempotency-Key");

		if (!values.hasMoreElements()) {
			throw invalidRequestKey();
		}

		String value = values.nextElement();

		if (value == null || values.hasMoreElements()) {
			throw invalidRequestKey();
		}

		return WeatherAssessmentRequestFactory.normalizeRequestId(value);
	}

	private WeatherAssessmentRequestException invalidClaimId() {
		return new WeatherAssessmentRequestException(HttpStatus.BAD_REQUEST, "INVALID_CLAIM_ID",
			"청구 ID는 양의 10진수 long 형식이어야 합니다.");
	}

	private WeatherAssessmentRequestException invalidRequestKey() {
		return new WeatherAssessmentRequestException(HttpStatus.BAD_REQUEST, "INVALID_ASSESSMENT_REQUEST_ID",
			"Idempotency-Key 헤더에 UUID 하나를 전달해야 합니다.");
	}
}