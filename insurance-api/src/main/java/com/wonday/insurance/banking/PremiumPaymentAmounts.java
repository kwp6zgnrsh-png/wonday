package com.wonday.insurance.banking;

import tools.jackson.databind.JsonNode;

final class PremiumPaymentAmounts {
    private PremiumPaymentAmounts() {}
    static long readHoney(JsonNode body) {
        JsonNode value = body.get("honeyAmount");
        if (value == null) return 0L; // 배포 전 현금 응답에만 호환된다. 요청과의 대조는 호출자가 수행한다.
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 0) {
            throw new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
        }
        return value.longValue();
    }
}
