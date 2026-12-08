package com.wonday.insurance.banklink;

import com.wonday.insurance.banking.WonbankHoneyBalanceClient;
import com.wonday.insurance.member.MemberPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
class InsuranceHoneyBalanceApi {
    private final InsuranceHoneyBalancePreparation preparation;
    private final WonbankHoneyBalanceClient client;

    @GetMapping(value = "/api/banking/honey/balance", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Balance> find(@AuthenticationPrincipal MemberPrincipal member) {
        // 로컬 트랜잭션을 커밋한 후 원뱅킹을 호출한다. 식별자는 브라우저에서 받지 않는다.
        var request = preparation.prepare(member.memberId());
        long balance = client.find(request);
        if (!request.equals(preparation.prepare(member.memberId()))) {
            throw new WonbankAccountLinkException(HttpStatus.CONFLICT, "WONBANK_ACCOUNT_SETTING_CHANGED",
                "계좌 연결이 변경되었습니다. 꿀머니를 다시 조회해 주세요.");
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Balance(balance));
    }

    record Balance(long balance) {}
}
