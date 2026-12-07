package com.wonday.wonbankapi.salary.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.wonday.wonbankapi.salary.entity.SalaryPaymentControl;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
public interface SalaryPaymentControlRepository extends JpaRepository<SalaryPaymentControl, Long> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
		select control
		from SalaryPaymentControl control
		where control.workAssignmentId = :workAssignmentId
		""")
	Optional<SalaryPaymentControl> findByWorkAssignmentIdForUpdate(@Param("workAssignmentId") long workAssignmentId);
}