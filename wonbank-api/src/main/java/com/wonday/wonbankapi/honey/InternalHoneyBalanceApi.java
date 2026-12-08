package com.wonday.wonbankapi.honey;

import com.wonday.wonbankapi.accountgrant.dto.AccountGrantVerificationRequest;
import com.wonday.wonbankapi.memberlink.security.MemberLinkServicePrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequiredArgsConstructor
public class InternalHoneyBalanceApi {
    private final InternalHoneyBalanceService service;

    @PostMapping(value = "/api/internal/honey/balance", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<InternalHoneyBalanceService.Balance> find(
        @AuthenticationPrincipal MemberLinkServicePrincipal principal,
        @Valid @RequestBody AccountGrantVerificationRequest request) {
        if (principal == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.find(principal.serviceCode(), request));
    }
}
