package com.wonday.wonbankapi.fx;

import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import lombok.RequiredArgsConstructor;
import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import static com.wonday.wonbankapi.fx.FxDtos.*;

@RestController
@RequestMapping(value = "/api/fx", produces = MediaType.APPLICATION_JSON_VALUE)
@RequiredArgsConstructor
public class FxApi {
    private final FxService service;
    @PostMapping("/accounts") public ResponseEntity<String> open(@AuthenticationPrincipal CustomerPrincipal p, @RequestBody OpenRequest r) { return saved(service.open(owner(p), r)); }
    @GetMapping("/accounts/{accountRef}/number") public ResponseEntity<Map<String,String>> number(@AuthenticationPrincipal CustomerPrincipal p, @PathVariable String accountRef) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.accountNumber(owner(p), accountRef)); }
    @PostMapping("/quotes") public ResponseEntity<QuoteResponse> quote(@AuthenticationPrincipal CustomerPrincipal p, @RequestBody QuoteRequest r) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.quote(owner(p), r)); }
    @PostMapping("/exchanges") public ResponseEntity<String> exchange(@AuthenticationPrincipal CustomerPrincipal p, @RequestBody ExchangeRequest r) { return saved(service.exchange(owner(p), r)); }
    @PostMapping("/transfers") public ResponseEntity<String> transfer(@AuthenticationPrincipal CustomerPrincipal p, @RequestBody TransferRequest r) { return saved(service.transfer(owner(p), r)); }
    @GetMapping("/operations/{requestRef}") public ResponseEntity<String> lookup(@AuthenticationPrincipal CustomerPrincipal p, @PathVariable String requestRef, @RequestParam String kind) { return saved(service.lookup(owner(p), kind, requestRef)); }
    private static Long owner(CustomerPrincipal p) { return p == null ? null : p.getCustomerId(); }
    private static ResponseEntity<String> saved(IdempotencyResponse r) { return ResponseEntity.status(r.statusCode()).contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).body(r.responsePayload()); }
}
