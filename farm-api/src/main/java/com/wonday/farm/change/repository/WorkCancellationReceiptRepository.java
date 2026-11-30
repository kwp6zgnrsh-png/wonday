package com.wonday.farm.change.repository;

import java.util.Optional;
import com.wonday.farm.change.entity.WorkCancellationReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkCancellationReceiptRepository extends JpaRepository<WorkCancellationReceipt, Long> {
    Optional<WorkCancellationReceipt> findByEmployerIdAndRequestKey(long employerId, String requestKey);
}
