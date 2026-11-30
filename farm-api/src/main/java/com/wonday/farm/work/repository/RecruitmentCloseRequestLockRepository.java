package com.wonday.farm.work.repository;

import java.util.Optional;
import com.wonday.farm.work.entity.RecruitmentCloseRequestLock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface RecruitmentCloseRequestLockRepository extends Repository<RecruitmentCloseRequestLock, Long> {
    @Modifying
    @Query(value = """
        insert into recruitment_close_request_lock (employer_id) values (:employerId)
        on duplicate key update employer_id = employer_id
        """, nativeQuery = true)
    void ensureExists(@Param("employerId") long employerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select requestLock from RecruitmentCloseRequestLock requestLock where requestLock.employerId = :employerId")
    Optional<RecruitmentCloseRequestLock> lockEmployer(@Param("employerId") long employerId);
}
