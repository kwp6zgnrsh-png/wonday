package com.wonday.wonbankapi.honey;

import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class HoneyBalanceApi {
    private final HoneyBalanceService service;

    @GetMapping(value = "/api/honey/balance", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<HoneyBalanceService.Balance> balance(@AuthenticationPrincipal @Nullable CustomerPrincipal principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(service.findOwned(principal == null ? null : principal.getCustomerId()));
    }
}
