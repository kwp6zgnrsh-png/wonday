package com.wonday.wonbankapi.honey;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class HoneySettlementSettings {
    private final String accountRef;

    public HoneySettlementSettings(@Value("${wonbank.honey.funding-account-ref:}") String value) {
        if (value == null || value.isBlank()) {
            accountRef = "";
        } else {
            String canonical = UUID.fromString(value).toString();
            if (!canonical.equalsIgnoreCase(value)) throw new IllegalArgumentException("꿀머니 정산 계좌는 UUID여야 합니다.");
            accountRef = canonical;
        }
    }

    public String requireFundingAccountRef() {
        if (accountRef.isEmpty()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
            "꿀머니 정산 계좌가 설정되지 않았습니다.");
        return accountRef;
    }
}
