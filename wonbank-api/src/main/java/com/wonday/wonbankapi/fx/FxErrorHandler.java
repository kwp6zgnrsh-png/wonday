package com.wonday.wonbankapi.fx;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.server.ResponseStatusException;
import com.wonday.wonbankapi.exchange.ExchangeRateService;
import com.wonday.wonbankapi.account.exception.AccountBalanceException;

@RestControllerAdvice(assignableTypes = FxApi.class)
public class FxErrorHandler {
    @ExceptionHandler(FxException.class) public ResponseEntity<ApiError> expected(FxException e) { return ResponseEntity.status(e.status).body(new ApiError(e.code, e.getMessage())); }
    @ExceptionHandler(ExchangeRateService.Unavailable.class) public ResponseEntity<ApiError> rates() { return ResponseEntity.status(503).body(new ApiError("EXCHANGE_RATES_UNAVAILABLE", "환율을 조회하지 못했습니다. 잠시 후 다시 시도해 주세요.")); }
    @ExceptionHandler(ResponseStatusException.class) public ResponseEntity<ApiError> conflict(ResponseStatusException e) { return ResponseEntity.status(e.getStatusCode()).body(new ApiError("FX_REQUEST_CONFLICT", e.getReason())); }
    @ExceptionHandler(HttpMessageNotReadableException.class) public ResponseEntity<ApiError> malformed() { return ResponseEntity.badRequest().body(new ApiError("FX_INVALID_REQUEST", "요청 형식을 확인해 주세요.")); }
    @ExceptionHandler(AccountBalanceException.class) public ResponseEntity<ApiError> balance() { return ResponseEntity.status(409).body(new ApiError("FX_BALANCE_CHANGED", "계좌 상태와 잔액을 다시 확인해 주세요.")); }
    @ExceptionHandler(Exception.class) public ResponseEntity<ApiError> unavailable() { return ResponseEntity.status(500).body(new ApiError("FX_UNAVAILABLE", "거래 결과를 확인하지 못했습니다. 기존 요청 결과를 다시 확인해 주세요.")); }
    public record ApiError(String code, String message) { }
}
