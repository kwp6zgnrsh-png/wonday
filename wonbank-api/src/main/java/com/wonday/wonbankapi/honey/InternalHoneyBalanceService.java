package com.wonday.wonbankapi.honey;

import com.wonday.wonbankapi.accountgrant.dto.AccountGrantVerificationRequest;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.service.AccountGrantVerificationService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class InternalHoneyBalanceService {
    private final AccountGrantVerificationService verification;
    private final ExternalMemberLinkRepository links;
    private final HoneyBalanceService balances;

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Balance find(ServiceCode service, AccountGrantVerificationRequest request) {
        if (service != ServiceCode.INSURANCE || request.scope() != Scope.PREMIUM_PAYMENT)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "보험료 출금 동의로만 꿀머니를 조회할 수 있습니다.");
        // 검증 서비스가 고객·연결·계좌·동의를 잠그고 현재 유효성을 확인한다.
        var verified = verification.verify(service, request);
        var link = links.findById(verified.linkId()).orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        long balance = balances.findOwned(link.getCustomerId()).balance();
        return new Balance(verified.externalMemberId(), verified.accountRef(), verified.grantRef(), balance);
    }

    public record Balance(String externalMemberId, String accountRef, String grantRef, long balance) {}
}
