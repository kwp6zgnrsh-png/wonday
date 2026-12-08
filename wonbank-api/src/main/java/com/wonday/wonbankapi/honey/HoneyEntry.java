package com.wonday.wonbankapi.honey;

import java.time.LocalDateTime;
import java.util.UUID;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "honey_entry")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class HoneyEntry {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "entry_ref", nullable = false, length = 36, columnDefinition = "char(36)")
    private String entryRef;
    @Column(name = "customer_id", nullable = false)
    private Long customerId;
    @Column(name = "entry_type", nullable = false, length = 24)
    private String entryType;
    @Column(name = "business_ref", nullable = false, length = 160)
    private String businessRef;
    @Column(name = "amount_signed", nullable = false)
    private long amountSigned;
    @Column(name = "balance_after", nullable = false)
    private long balanceAfter;
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    // wallet.debit 후 같은 트랜잭션에서 호출한다. 업무 키는 회차 단위로 유일하다.
    public static HoneyEntry premiumPayment(HoneyWallet wallet, String businessRef, long amount, LocalDateTime now) {
        if (wallet == null || amount <= 0 || businessRef == null || !businessRef.matches("premium:[1-9][0-9]*:[1-9][0-9]*") || now == null)
            throw new IllegalArgumentException("유효한 꿀머니 수납 원장 정보가 필요합니다.");
        HoneyEntry entry = new HoneyEntry();
        entry.entryRef = UUID.randomUUID().toString();
        entry.customerId = wallet.getCustomerId();
        entry.entryType = "PREMIUM_PAYMENT";
        entry.businessRef = businessRef;
        entry.amountSigned = -amount;
        entry.balanceAfter = wallet.getBalance();
        entry.createdAt = now;
        return entry;
    }
}
