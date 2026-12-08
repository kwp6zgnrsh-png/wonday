package com.wonday.wonbankapi.admin.api;

import com.wonday.wonbankapi.admin.service.AdminInsurerOperatingAccountService;
import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.insurer.dto.InsurerOperatingAccountRequest;
import com.wonday.wonbankapi.insurer.dto.InsurerOperatingAccountResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
public class AdminRewardPoolAccountApi {
    private final AdminInsurerOperatingAccountService service;

    @PostMapping(value = "/api/admin/rewards/pool-accounts", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<InsurerOperatingAccountResponse> create(@AuthenticationPrincipal CustomerPrincipal principal,
        @RequestBody InsurerOperatingAccountRequest request) {
        var result = service.createRewardPool(principal == null ? null : principal.getCustomerId(), request);
        return ResponseEntity.status(result.accountCreated() ? HttpStatus.CREATED : HttpStatus.OK)
            .cacheControl(CacheControl.noStore()).body(result);
    }
}
