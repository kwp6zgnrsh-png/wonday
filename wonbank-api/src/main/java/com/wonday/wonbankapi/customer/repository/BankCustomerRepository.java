package com.wonday.wonbankapi.customer.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.wonday.wonbankapi.customer.entity.BankCustomer;

public interface BankCustomerRepository extends JpaRepository<BankCustomer, Long> {

	boolean existsByLoginId(String loginId);

	Optional<BankCustomer> findByLoginId(String loginId);
}