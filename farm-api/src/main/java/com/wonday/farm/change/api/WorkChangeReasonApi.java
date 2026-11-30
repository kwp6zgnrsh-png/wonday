package com.wonday.farm.change.api;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.change.dto.WorkChangeReasonRequest;
import com.wonday.farm.change.dto.WorkChangeResultResponse;
import com.wonday.farm.change.service.WorkChangeReasonService;
import com.wonday.farm.change.validation.WorkChangeReasonInput;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 고용주·근로자 ID는 요청 본문에서 받지 않고 로그인 세션에서 가져온다.
@RestController
@RequestMapping(value = "/api/work-assignments/{assignmentId}/change", produces = "application/json;charset=UTF-8")
public class WorkChangeReasonApi {
    private final WorkChangeReasonService service;

    public WorkChangeReasonApi(WorkChangeReasonService service) { this.service = service; }

    @GetMapping
    public ResponseEntity<WorkChangeResultResponse> find(@AuthenticationPrincipal FarmPrincipal member,
            @PathVariable("assignmentId") String assignmentId) {
        if (member == null) throw new AccessDeniedException("Farm session required");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(service.find(member.memberId(), WorkChangeReasonInput.id(assignmentId)));
    }

    // consumes를 매핑에 두지 않아 본문 형식 오류도 전용 처리기의 415 JSON으로 안내한다.
    @PutMapping("/reason")
    public ResponseEntity<WorkChangeResultResponse> update(@AuthenticationPrincipal FarmPrincipal member,
            @PathVariable("assignmentId") String assignmentId, @RequestBody WorkChangeReasonRequest request) {
        if (member == null) throw new AccessDeniedException("Employer session required");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(service.update(member.memberId(), WorkChangeReasonInput.id(assignmentId), request));
    }
}
