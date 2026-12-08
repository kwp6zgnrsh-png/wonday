package com.wonday.insurance.banklink;

import com.wonday.insurance.banking.WonbankAccountGrantVerificationRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class InsuranceHoneyBalancePreparation {
    private final WonbankPremiumDebitAccountReader accounts;

    @Transactional
    public WonbankAccountGrantVerificationRequest prepare(long memberId) {
        var account = accounts.readForPayment(memberId);
        return new WonbankAccountGrantVerificationRequest(Long.toString(memberId), account.accountRef(),
            account.grantRef(), WonbankAccountLink.Purpose.PREMIUM_PAYMENT);
    }
}
