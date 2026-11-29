package com.wonday.farm.change.repository;

import java.util.Optional;
import com.wonday.farm.change.entity.WorkCancellationRequestLock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface WorkCancellationRequestLockRepository extends Repository<WorkCancellationRequestLock, Long> {
    @Modifying
    @Query(value = """
        insert into work_cancellation_request_lock (employer_id) values (:employerId)
        on duplicate key update employer_id = employer_id
        """, nativeQuery = true)
    void ensureExists(@Param("employerId") long employerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select requestLock from WorkCancellationRequestLock requestLock where requestLock.employerId = :employerId")
    Optional<WorkCancellationRequestLock> lockEmployer(@Param("employerId") long employerId);
}
