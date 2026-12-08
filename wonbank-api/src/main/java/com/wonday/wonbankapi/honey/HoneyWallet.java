package com.wonday.wonbankapi.honey;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "honey_wallet")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class HoneyWallet {
    @Id
    @Column(name = "customer_id")
    private Long customerId;

    @Column(nullable = false)
    private long balance;

    @Version
    @Column(nullable = false)
    private long version;

    public HoneyWallet(long customerId) {
        if (customerId <= 0) throw new IllegalArgumentException("고객 ID는 양수여야 합니다.");
        this.customerId = customerId;
    }

    public void credit(long amount) {
        requirePositive(amount);
        // 덧셈 오버플로도 변경 전에 거절한다.
        balance = Math.addExact(balance, amount);
    }

    public void debit(long amount) {
        requirePositive(amount);
        if (amount > balance) throw new IllegalStateException("사용 가능한 꿀머니가 부족합니다.");
        balance -= amount;
    }

    private static void requirePositive(long amount) {
        if (amount <= 0) throw new IllegalArgumentException("꿀머니 금액은 양수여야 합니다.");
    }
}
