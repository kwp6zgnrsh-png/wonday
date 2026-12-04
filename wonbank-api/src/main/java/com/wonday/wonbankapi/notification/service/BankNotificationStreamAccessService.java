package com.wonday.wonbankapi.notification.service;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class BankNotificationStreamAccessService {

	private final BankCustomerRepository customers;

	@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public Set<Long> findActiveCustomerIds(Set<Long> customerIds) {
		Objects.requireNonNull(customerIds, "확인할 고객 ID가 필요합니다.");

		if (customerIds.isEmpty()) {
			return Set.of();
		}

		return customers.findAllById(customerIds)
			.stream()
			.filter(customer -> customer.getStatus() == CustomerStatus.ACTIVE)
			.map(BankCustomer::getId)
			.collect(Collectors.toUnmodifiableSet());
	}
}