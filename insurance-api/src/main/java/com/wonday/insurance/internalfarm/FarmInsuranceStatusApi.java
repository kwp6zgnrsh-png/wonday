package com.wonday.insurance.internalfarm;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.transaction.TransactionException;

@RestController
@RequestMapping("/api/internal/farm/workers")
@RequiredArgsConstructor
class FarmInsuranceStatusApi {

	private final FarmInsuranceStatusService service;

	@GetMapping("/{workerId}/insurance-status")
	ResponseEntity<?> status(@PathVariable String workerId) {
		long id;
		try {
			if (!workerId.matches("[1-9][0-9]*")) throw new NumberFormatException();
			id = Long.parseLong(workerId);
		} catch (NumberFormatException exception) {
			return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
				.body(new ApiError("INVALID_WORKER_ID", "근로자 ID는 양의 정수여야 합니다."));
		}
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new StatusResponse(service.find(id)));
	}

	@ExceptionHandler({DataAccessException.class, TransactionException.class})
	ResponseEntity<ApiError> unavailable() {
		// 조회 실패를 NOT_INSURED로 바꾸지 않으며 DB 오류의 내부 내용도 노출하지 않는다.
		return ResponseEntity.internalServerError().cacheControl(CacheControl.noStore())
			.body(new ApiError("INSURANCE_STATUS_UNAVAILABLE", "보험 가입 상태를 확인하지 못했습니다. 잠시 후 다시 시도해 주세요."));
	}

	record StatusResponse(FarmInsuranceStatusService.Status status) {}
	record ApiError(String code, String message) {}
}
