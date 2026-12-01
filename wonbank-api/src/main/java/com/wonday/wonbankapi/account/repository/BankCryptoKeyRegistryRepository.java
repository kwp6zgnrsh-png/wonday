package com.wonday.wonbankapi.account.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.wonday.wonbankapi.account.entity.BankCryptoKeyRegistry;

public interface BankCryptoKeyRegistryRepository extends JpaRepository<BankCryptoKeyRegistry, String> {

	@Query("""
		select registry
		from BankCryptoKeyRegistry registry
		where registry.keyPurpose = :keyPurpose
		""")
	Optional<BankCryptoKeyRegistry> findByPurpose(@Param("keyPurpose") String keyPurpose);
}