package com.wonday.wonbankapi.accountgrant.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AccountGrantRevokeService {

	private final BankCustomerRepository customers;
	private final AccountAccessGrantRepository grants;
	private final Clock clock;

	@Transactional
	public void revoke(Long customerId, String grantRef) {
		customers.findForAccountGrantById(customerId)
			.orElseThrow(() -> new ResponseStatusException(
				HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."));

		AccountAccessGrant grant = grants
			.findForRevokeByGrantRefAndCustomerId(grantRef, customerId)
			.orElseThrow(() -> new ResponseStatusException(
				HttpStatus.NOT_FOUND, "동의를 찾을 수 없습니다."));

		if (grant.getRevokedAt() != null) {
			return;
		}

		LocalDateTime nowUtc = OffsetDateTime.now(clock)
			.withOffsetSameInstant(ZoneOffset.UTC)
			.toLocalDateTime()
			.truncatedTo(ChronoUnit.MICROS);

		grant.revoke(nowUtc);
		grants.saveAndFlush(grant);
	}
}