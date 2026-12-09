package com.wonday.wonbankapi.exchange;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ExchangeRateApi {
    private final ExchangeRateService service;
    public ExchangeRateApi(ExchangeRateService service) { this.service = service; }

    @GetMapping("/api/exchange-rates")
    public ExchangeRateService.Rates latest() { return service.latest(); }

    @ExceptionHandler(ExchangeRateService.Unavailable.class)
    public ResponseEntity<Error> unavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
            .body(new Error("EXCHANGE_RATES_UNAVAILABLE", "환율 정보를 조회하지 못했습니다. 잠시 후 다시 시도해 주세요."));
    }
    public record Error(String code, String message) { }
}
