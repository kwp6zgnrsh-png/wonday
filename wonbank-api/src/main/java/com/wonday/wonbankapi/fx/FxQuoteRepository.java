package com.wonday.wonbankapi.fx;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
public interface FxQuoteRepository extends JpaRepository<FxQuote, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<FxQuote> findForExecutionByQuoteRefAndCustomerId(String quoteRef, Long customerId);
}
