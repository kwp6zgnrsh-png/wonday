package com.wonday.farm.work.repository;

import java.util.Optional;
import com.wonday.farm.work.entity.RecruitmentCloseReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecruitmentCloseReceiptRepository extends JpaRepository<RecruitmentCloseReceipt, Long> {
    Optional<RecruitmentCloseReceipt> findByEmployerIdAndRequestKey(long employerId, String requestKey);
}
