package com.wonday.wonbankapi.honey;

import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class HoneyBalanceService {
    private final BankCustomerRepository customers;
    private final HoneyWalletRepository wallets;

    @Transactional(readOnly = true)
    public Balance findOwned(@Nullable Long customerId) {
        if (customerId == null || customerId <= 0) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var customer = customers.findById(customerId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        if (customer.getStatus() != CustomerStatus.ACTIVE || customer.getCustomerType() != CustomerType.INDIVIDUAL) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "개인 고객의 꿀머니만 조회할 수 있습니다.");
        }
        // 잔액 조회만으로 지갑을 생성하거나 포인트를 적립하지 않는다.
        long balance = wallets.findById(customerId).map(HoneyWallet::getBalance).orElse(0L);
        return new Balance(balance, customer.getCustomerRef());
    }

    public record Balance(long balance, String customerRef) {}
}
