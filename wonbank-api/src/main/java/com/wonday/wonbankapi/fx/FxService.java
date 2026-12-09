package com.wonday.wonbankapi.fx;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.exchange.ExchangeRateService;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.repository.IdempotencyRequestRepository;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import static com.wonday.wonbankapi.fx.FxDtos.*;

@Service
@RequiredArgsConstructor
public class FxService {
    private final FxAccess access;
    private final FxProcessor processor;
    private final ExchangeRateService rates;
    private final IdempotencyService idempotency;
    private final IdempotencyRequestRepository requests;
    private final BankAccountRepository accounts;
    private final AccountNumberCrypto crypto;
    private final ObjectMapper json;

    public IdempotencyResponse open(Long owner, OpenRequest request) {
        access.requireForeign(owner);
        String key = ref(request.requestRef());
        return execute(owner, "OPEN", key, "USD", () -> processor.open(owner, key));
    }
    public QuoteResponse quote(Long owner, QuoteRequest request) {
        access.requireForeign(owner);
        ref(request.sourceAccountRef()); ref(request.destinationAccountRef());
        var rate = rates.latest().rates().stream().filter(r -> "USD".equals(r.currency())).findFirst().orElseThrow(ExchangeRateService.Unavailable::new);
        return processor.quote(owner, request, rate);
    }
    public IdempotencyResponse exchange(Long owner, ExchangeRequest request) {
        access.requireForeign(owner);
        ExchangeRequest canonical = new ExchangeRequest(ref(request.requestRef()), ref(request.quoteRef()));
        return execute(owner, "EXCHANGE", canonical.requestRef(), canonical.quoteRef(), () -> processor.exchange(owner, canonical));
    }
    public IdempotencyResponse transfer(Long owner, TransferRequest request) {
        access.requireForeign(owner);
        if (request.destinationAccountNumber() == null || !request.destinationAccountNumber().matches("[0-9]{13}")) {
            throw new FxException(400, "FX_INVALID_ACCOUNT", "계좌번호는 숫자 13자리로 입력해 주세요.");
        }
        TransferRequest canonical = new TransferRequest(ref(request.requestRef()), ref(request.sourceAccountRef()), request.destinationAccountNumber(),
            FxMoney.display(FxMoney.minor(request.amount(), "USD"), "USD"));
        return execute(owner, "TRANSFER", canonical.requestRef(), json.writeValueAsString(canonical), () -> processor.transfer(owner, canonical));
    }
    public IdempotencyResponse lookup(Long owner, String kind, String requestRef) {
        access.requireForeign(owner);
        if (!java.util.Set.of("OPEN", "EXCHANGE", "TRANSFER").contains(kind)) throw new FxException(400, "FX_INVALID_REQUEST", "요청 종류를 확인해 주세요.");
        var request = requests.findByClientServiceAndOperationAndRequestKey(ClientService.WONBANK, operation(kind), ref(requestRef)).orElseThrow(FxProcessor::notFound);
        if (!request.isCompleted()) throw FxProcessor.notFound();
        var data = json.readTree(request.getResponsePayload());
        var account = data.get(kind.equals("OPEN") ? "accountRef" : "sourceAccountRef");
        if (account == null || !account.isString() || accounts.findTargetByAccountRefAndCustomerId(account.asString(), owner).isEmpty()) throw FxProcessor.notFound();
        return new IdempotencyResponse(200, request.getResponsePayload());
    }
    public Map<String, String> accountNumber(Long owner, String accountRef) {
        access.requireForeign(owner);
        var account = accounts.findByAccountRefAndCustomerId(ref(accountRef), owner).orElseThrow(FxProcessor::notFound);
        String ciphertext = accounts.findUsdCiphertext(account.getAccountRef(), owner).orElseThrow(FxProcessor::notFound);
        return Map.of("accountRef", account.getAccountRef(), "accountNumber", crypto.decrypt(account.getBankCode(), ciphertext), "bankCode", account.getBankCode());
    }
    private IdempotencyResponse execute(Long owner, String kind, String key, String body, Supplier<Object> action) {
        String fingerprint;
        try { fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsString(
            java.util.List.of("wonbank-fx-v1", owner.toString(), kind, key, body)).getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        return idempotency.execute(ClientService.WONBANK, operation(kind), key, fingerprint,
            id -> new IdempotencyResponse(kind.equals("OPEN") ? 201 : 200, json.writeValueAsString(action.get())));
    }
    private static String operation(String kind) { return "FX_" + kind + "_V1"; }
    static String ref(String value) {
        try {
            if (value == null) throw new IllegalArgumentException();
            String canonical = UUID.fromString(value).toString();
            if (!canonical.equalsIgnoreCase(value)) throw new IllegalArgumentException();
            return canonical;
        } catch (IllegalArgumentException failure) { throw new FxException(400, "FX_INVALID_REFERENCE", "요청 참조값은 UUID 형식이어야 합니다."); }
    }
}
