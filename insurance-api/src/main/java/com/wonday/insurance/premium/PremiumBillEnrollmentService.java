package com.wonday.insurance.premium;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class PremiumBillEnrollmentService {

	private final PremiumBillCreationService creationService;

	@Transactional(propagation = Propagation.MANDATORY)
	public void createForContract(long memberId, long contractId) {
		creationService.createIfAbsent(memberId, contractId);
	}
}