package com.wonday.farm.job.api;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.job.dto.WorkerJobPostingResponse;
import com.wonday.farm.job.dto.WorkerJobPostingsResponse;
import com.wonday.farm.job.service.WorkerJobPostingQueryService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(value = "/api/job-postings", produces = "application/json;charset=UTF-8")
public class WorkerJobPostingApi {
	private final WorkerJobPostingQueryService service;

	public WorkerJobPostingApi(WorkerJobPostingQueryService service) { this.service = service; }

	@GetMapping
	public WorkerJobPostingsResponse list(@AuthenticationPrincipal FarmPrincipal worker,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
			@RequestParam(required = false) java.util.List<String> regions,
			@RequestParam(required = false) java.util.List<String> cropCodes,
			@RequestParam(required = false) java.util.List<String> workGroupIds,
			@RequestParam(required = false) java.util.List<String> dates,
			@RequestParam(required = false) String startTime, @RequestParam(required = false) String endTime,
			@RequestParam(required = false, name = "q") String q, jakarta.servlet.http.HttpServletRequest request) {
        com.wonday.farm.job.service.JobPostingSearch.validateRequestTarget(request.getRequestURI(), request.getQueryString());
		var search = com.wonday.farm.job.service.JobPostingSearch.parse(regions, cropCodes, workGroupIds, dates, startTime, endTime, q);
		return search.active() ? service.list(worker.memberId(), page, size, search) : service.list(worker.memberId(), page, size);
	}

    @GetMapping("/calendar")
    public org.springframework.http.ResponseEntity<WorkerJobPostingQueryService.CalendarMonth> calendar(@AuthenticationPrincipal FarmPrincipal worker,
            @RequestParam String month, @RequestParam(required=false) java.util.List<String> regions,
            @RequestParam(required=false) java.util.List<String> cropCodes, @RequestParam(required=false) java.util.List<String> workGroupIds,
            jakarta.servlet.http.HttpServletRequest request) {
        com.wonday.farm.job.service.JobPostingSearch.validateRequestTarget(request.getRequestURI(), request.getQueryString());
        var search = com.wonday.farm.job.service.JobPostingSearch.parse(regions,cropCodes,workGroupIds,null,null,null,null);
        return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(service.calendar(worker.memberId(),month,search));
    }

	// Java 직접 호출과 기존 조회 계약을 유지한다.
	public WorkerJobPostingsResponse list(FarmPrincipal worker, int page, int size) { return service.list(worker.memberId(), page, size); }

	@GetMapping("/{jobPostingId}")
	public WorkerJobPostingResponse detail(@AuthenticationPrincipal FarmPrincipal worker, @PathVariable long jobPostingId) {
		return service.detail(worker.memberId(), jobPostingId);
	}
}
