package com.wonday.insurance.contract;

import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class ContractStatusCatalog {

	private final ContractRepository contracts;

	@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
	public boolean hasValidContract(long memberId, LocalDateTime now) {
		return contracts.hasValidContract(memberId, now);
	}
}
