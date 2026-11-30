package com.wonday.insurance.platform;

import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PlatformWorkerCatalog {

	private final PlatformLinkRepository links;

	@Transactional(propagation = Propagation.MANDATORY, readOnly = true)
	public Optional<Long> findVerifiedMemberId(long workerId) {
		return links.findVerifiedMemberIdByWorkerId(workerId);
	}
}
