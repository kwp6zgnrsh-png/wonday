package com.wonday.insurance.consultation;

import com.wonday.insurance.member.MemberPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/consultation")
class ConsultationApi {
    private final ConsultationService service;
    ConsultationApi(ConsultationService service) { this.service = service; }

    @GetMapping("/status")
    ResponseEntity<ConsultationService.Availability> status() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.availability());
    }

    @PostMapping("/messages")
    ResponseEntity<ConsultationResponse> consult(@AuthenticationPrincipal MemberPrincipal principal,
            @Valid @RequestBody ConsultationRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.consult(principal.memberId(), request));
    }
}
