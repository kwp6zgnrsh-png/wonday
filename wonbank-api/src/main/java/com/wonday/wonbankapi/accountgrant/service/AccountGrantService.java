package com.wonday.wonbankapi.accountgrant.service;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.entity.BankAccount.AccountStatus;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantRequest;
import com.wonday.wonbankapi.accountgrant.dto.AccountGrantResponse;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant;
import com.wonday.wonbankapi.accountgrant.entity.AccountAccessGrant.Scope;
import com.wonday.wonbankapi.accountgrant.repository.AccountAccessGrantRepository;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AccountGrantService {

	private static final String CONSENT_VERSION = "v1";
	private static final LocalDateTime MYSQL_DATETIME_MIN = LocalDateTime.of(1000, 1, 1, 0, 0);
	private static final LocalDateTime MYSQL_DATETIME_MAX = LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000);

	private final BankCustomerRepository customers;
	private final ExternalMemberLinkRepository links;
	private final BankAccountRepository accounts;
	private final AccountAccessGrantRepository grants;
	private final Clock clock;

	@Transactional
	public AccountGrantResponse create(Long customerId, AccountGrantRequest request) {
		if (request.scope() != Scope.ACCOUNT_VERIFY) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "현재는 계좌 확인 동의만 지원합니다.");
		}

		if (!CONSENT_VERSION.equals(request.consentVersion())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "동의 버전을 확인해 주세요.");
		}

		BankCustomer customer = customers.findForAccountGrantById(customerId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."));

		if (customer.getStatus() != CustomerStatus.ACTIVE || customer.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "계좌 사용 동의를 생성할 수 없는 고객입니다.");
		}

		ExternalMemberLink link = links.findForGrantByIdAndCustomerId(request.linkId(), customerId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "본인의 회원 연결을 찾을 수 없습니다."));

		if (!link.isActive()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "철회된 회원 연결입니다.");
		}

		String accountRef = UUID.fromString(request.accountRef()).toString();

		BankAccount account = accounts.findForGrantByAccountRefAndCustomerId(accountRef, customerId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "본인의 계좌를 찾을 수 없습니다."));

		if (account.getStatus() != AccountStatus.ACTIVE) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "활성 계좌에만 동의할 수 있습니다.");
		}

		LocalDateTime nowUtc = OffsetDateTime.now(clock)
			.withOffsetSameInstant(ZoneOffset.UTC)
			.toLocalDateTime()
			.truncatedTo(ChronoUnit.MICROS);

		LocalDateTime expiresAt = normalizeExpiresAt(request.expiresAt());

		if (expiresAt != null && !expiresAt.isAfter(nowUtc)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "만료 시각은 현재 시각보다 늦어야 합니다.");
		}

		if (grants.findByLinkIdAndAccountIdAndScopeAndRevokedAtIsNull(link.getId(), account.getId(), request.scope())
			.isPresent()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "기존 동의를 철회한 뒤 다시 생성해 주세요.");
		}

		AccountAccessGrant grant = new AccountAccessGrant(link.getId(), customerId, link.getServiceCode(),
			account.getId(), request.scope(), CONSENT_VERSION, nowUtc, expiresAt);

		AccountAccessGrant saved = grants.saveAndFlush(grant);

		return AccountGrantResponse.from(saved, account.getAccountRef());
	}

	private LocalDateTime normalizeExpiresAt(OffsetDateTime value) {
		if (value == null) {
			return null;
		}

		LocalDateTime expiresAt;

		try {
			expiresAt = value.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime().truncatedTo(ChronoUnit.MICROS);
		} catch (DateTimeException exception) {
			throw invalidExpiresAt();
		}

		if (expiresAt.isBefore(MYSQL_DATETIME_MIN) || expiresAt.isAfter(MYSQL_DATETIME_MAX)) {
			throw invalidExpiresAt();
		}

		return expiresAt;
	}

	private ResponseStatusException invalidExpiresAt() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "만료 시각이 허용 범위를 벗어났습니다.");
	}
}