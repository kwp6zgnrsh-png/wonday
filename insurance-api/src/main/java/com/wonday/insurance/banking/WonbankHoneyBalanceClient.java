package com.wonday.insurance.banking;

import com.wonday.insurance.banklink.WonbankAccountLinkException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

@Component
@RequiredArgsConstructor
public class WonbankHoneyBalanceClient {
    private final WonbankHttpClient http;
    private final ObjectMapper json;

    @Transactional(propagation = Propagation.NEVER)
    public long find(WonbankAccountGrantVerificationRequest request) {
        var response = http.post("/api/internal/honey/balance", json.writeValueAsString(request));
        if (response.statusCode() != 200) {
            if (response.statusCode() == 403) throw new WonbankAccountLinkException(HttpStatus.CONFLICT,
                "WONBANK_ACCOUNT_SETTING_INVALID", "보험료 출금 계좌와 동의를 다시 확인해 주세요.");
            throw new WonbankCommunicationException(WonbankCommunicationException.Reason.TRANSPORT_ERROR);
        }
        try {
            var body = json.reader().with(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(response.body());
            if (body == null || !body.isObject() || !body.path("externalMemberId").isString()
                || !body.path("accountRef").isString() || !body.path("grantRef").isString() || !request.externalMemberId().equals(body.path("externalMemberId").asString())
                || !request.accountRef().equals(body.path("accountRef").asString())
                || !request.grantRef().equals(body.path("grantRef").asString())) throw invalid();
            var balance = body.get("balance");
            if (balance == null || !balance.isIntegralNumber() || !balance.canConvertToLong() || balance.longValue() < 0)
                throw invalid();
            return balance.longValue();
        } catch (tools.jackson.core.JacksonException exception) {
            throw invalid();
        }
    }

    private WonbankCommunicationException invalid() {
        return new WonbankCommunicationException(WonbankCommunicationException.Reason.INVALID_RESPONSE);
    }
}
