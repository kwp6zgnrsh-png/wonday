package com.wonday.wonbankapi.fx;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import com.wonday.wonbankapi.account.entity.BankAccount;

@Entity
@Table(name = "fx_quote")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FxQuote {
    @Id @Column(name = "quote_ref", length = 36, columnDefinition = "char(36)") private String quoteRef;
    @Column(name = "customer_id", nullable = false) private Long customerId;
    @Column(name = "source_account_id", nullable = false) private Long sourceAccountId;
    @Column(name = "destination_account_id", nullable = false) private Long destinationAccountId;
    @Column(name = "source_currency", nullable = false, length = 3, columnDefinition = "char(3)") private String sourceCurrency;
    @Column(name = "destination_currency", nullable = false, length = 3, columnDefinition = "char(3)") private String destinationCurrency;
    @Column(name = "debit_amount", nullable = false) private long debitAmount;
    @Column(name = "credit_amount", nullable = false) private long creditAmount;
    @Column(name = "krw_per_usd", nullable = false, precision = 24, scale = 8) private BigDecimal krwPerUsd;
    @Column(name = "rate_date", nullable = false) private LocalDate rateDate;
    @Column(name = "created_at", nullable = false) private LocalDateTime createdAt;
    @Column(name = "expires_at", nullable = false) private LocalDateTime expiresAt;
    @Column(name = "used_at") private LocalDateTime usedAt;

    static FxQuote issue(Long customer, BankAccount source, BankAccount destination, long debit, BigDecimal rate, LocalDate date, LocalDateTime now) {
        FxQuote q = new FxQuote();
        q.quoteRef = UUID.randomUUID().toString(); q.customerId = customer;
        q.sourceAccountId = source.getId(); q.destinationAccountId = destination.getId();
        q.sourceCurrency = source.getCurrency(); q.destinationCurrency = destination.getCurrency();
        q.debitAmount = debit; q.creditAmount = FxMoney.convert(debit, q.sourceCurrency, rate);
        q.krwPerUsd = rate; q.rateDate = date; q.createdAt = now; q.expiresAt = now.plusMinutes(2);
        return q;
    }
    void consume(LocalDateTime now) {
        if (usedAt != null) throw new FxException(409, "FX_QUOTE_USED", "이미 사용한 환율 견적입니다. 기존 환전 결과를 확인해 주세요.");
        if (!now.isBefore(expiresAt)) throw new FxException(409, "FX_QUOTE_EXPIRED", "환율 유효시간이 지났습니다. 환율을 다시 확인해 주세요.");
        usedAt = now;
    }
}
