package com.wonday.farm.job.api;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.dto.MyJobPostingsResponse;
import com.wonday.farm.job.service.JobPostingQueryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MyJobPostingApi {
	private final JobPostingQueryService service;

	public MyJobPostingApi(JobPostingQueryService service) {
		this.service = service;
	}

	@GetMapping(value = "/api/job-postings/mine", produces = "application/json;charset=UTF-8")
	public ResponseEntity<MyJobPostingsResponse> mine(@AuthenticationPrincipal FarmPrincipal employer) {
		// 요청 파라미터로 소유자를 선택할 수 없으며, 세션의 회원 ID만 조회 조건에 사용한다.
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.findMine(employer.memberId()));
	}
}
