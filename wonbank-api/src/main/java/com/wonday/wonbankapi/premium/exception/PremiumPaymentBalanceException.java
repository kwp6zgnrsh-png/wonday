package com.wonday.wonbankapi.premium.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class PremiumPaymentBalanceException extends ResponseStatusException {
    public enum Asset { CASH, HONEY, FUNDING }
    private final Asset asset;

    public PremiumPaymentBalanceException(Asset asset) {
        super(HttpStatus.CONFLICT, switch (asset) {
            case CASH -> "보험료 출금 계좌의 잔액이 부족합니다.";
            case HONEY -> "사용 가능한 꿀머니가 부족합니다.";
            case FUNDING -> "꿀머니 정산 재원이 부족합니다.";
        });
        this.asset = asset;
    }

    public String code() { return "PREMIUM_PAYMENT_INSUFFICIENT_" + asset.name(); }
}
