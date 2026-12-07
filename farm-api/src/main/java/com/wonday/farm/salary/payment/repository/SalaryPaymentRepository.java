package com.wonday.farm.salary.payment.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.wonday.farm.salary.payment.entity.SalaryPayment;

import jakarta.persistence.LockModeType;

/* kwp6zgnrsh */
public interface SalaryPaymentRepository extends JpaRepository<SalaryPayment, Long> {

	Optional<SalaryPayment> findByWorkAssignmentId(long workAssignmentId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
		select payment
		from SalaryPayment payment
		where payment.workAssignmentId = :workAssignmentId
		""")
	Optional<SalaryPayment> findByWorkAssignmentIdForUpdate(@Param("workAssignmentId") long workAssignmentId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("""
		select payment
		from SalaryPayment payment
		where payment.id = :paymentId
		""")
	Optional<SalaryPayment> findByIdForUpdate(@Param("paymentId") long paymentId);

	@Query("""
		select payment
		from SalaryPayment payment
		where payment.workAssignmentId = :workAssignmentId
		  and (
		      payment.employerId = :memberId
		      or payment.workerId = :memberId
		  )
		""")
	Optional<SalaryPayment> findOwnedByWorkAssignmentId(@Param("memberId") long memberId,
		@Param("workAssignmentId") long workAssignmentId);
}