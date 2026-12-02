package com.wonday.insurance.member;

import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
class MemberConsentDraftApi {
    private final MemberConsentDraftService drafts;
    private final MemberAccessService access;
    @GetMapping("/api/member/consent-draft")
    ResponseEntity<MemberConsentDraftService.Draft> read(@AuthenticationPrincipal MemberPrincipal member) {
        access.requireWorker(member.memberId());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(drafts.read(member.memberId()));
    }
}
