package com.wonday.wonbankapi.fx;

import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;

@Service
@RequiredArgsConstructor
public class FxAccess {
    private final BankCustomerRepository customers;
    public BankCustomer requireForeign(Long id) {
        if (id == null || id <= 0) throw new FxException(401, "UNAUTHORIZED", "원뱅킹 로그인이 필요합니다.");
        BankCustomer customer = customers.findById(id).orElseThrow(() -> new FxException(401, "UNAUTHORIZED", "다시 로그인해 주세요."));
        requireEligible(customer);
        return customer;
    }
    public void requireEligible(BankCustomer customer) {
        if (customer.getStatus() != BankCustomer.CustomerStatus.ACTIVE || customer.getCustomerType() != BankCustomer.CustomerType.INDIVIDUAL
            || customer.getNationalityType() != BankCustomer.NationalityType.FOREIGN) {
            throw new FxException(403, "FX_FOREIGN_CUSTOMER_REQUIRED", "USD 계좌는 활성 외국인 개인 회원만 이용할 수 있습니다.");
        }
    }
}
