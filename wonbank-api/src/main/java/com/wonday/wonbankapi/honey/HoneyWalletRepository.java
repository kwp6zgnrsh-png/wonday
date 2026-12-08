package com.wonday.wonbankapi.honey;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface HoneyWalletRepository extends JpaRepository<HoneyWallet, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select wallet from HoneyWallet wallet where wallet.customerId = :customerId")
    Optional<HoneyWallet> findForUpdate(@Param("customerId") Long customerId);
}
