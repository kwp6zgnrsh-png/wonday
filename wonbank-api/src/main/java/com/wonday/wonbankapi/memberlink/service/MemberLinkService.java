package com.wonday.wonbankapi.memberlink.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.crypto.CustomerIdentityCrypto;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.entity.BankCustomer.IdentityType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.memberlink.dto.MemberLinkRequest;
import com.wonday.wonbankapi.memberlink.dto.MemberLinkResponse;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.memberlink.exception.OneWonVerificationRequiredException;
import com.wonday.wonbankapi.memberlink.repository.ExternalMemberLinkRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class MemberLinkService {

	private final BankCustomerRepository customers;
	private final ExternalMemberLinkRepository links;
	private final CustomerIdentityCrypto identityCrypto;
	private final Clock clock;

	@Transactional
	public MemberLinkResponse link(ServiceCode serviceCode, MemberLinkRequest request) {
		if (serviceCode == ServiceCode.FARM) {
			throw new OneWonVerificationRequiredException();
		}

		IdentityType identityType = switch (request.nationalityType()) {
			case DOMESTIC -> IdentityType.RESIDENT_REGISTRATION_NUMBER;
			case FOREIGN -> IdentityType.FOREIGN_REGISTRATION_NUMBER;
		};

		String identityHmac = identityCrypto.fingerprint(identityType, request.identityNumber());

		BankCustomer customer = customers.findForMemberLinkByIdentityHmac(identityHmac)
			.orElseThrow(this::customerNotMatched);

		boolean matches = request.name().strip().equals(customer.getName())
			&& request.nationalityType() == customer.getNationalityType() && identityType == customer.getIdentityType()
			&& request.phone().equals(customer.getPhone());

		if (!matches) {
			throw customerNotMatched();
		}

		if (customer.getStatus() != CustomerStatus.ACTIVE || customer.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "연결할 수 없는 고객 상태입니다.");
		}

		Optional<ExternalMemberLink> existing = links.findByServiceCodeAndExternalMemberIdAndRevokedAtIsNull(
			serviceCode, request.externalMemberId());

		if (existing.isPresent()) {
			ExternalMemberLink existingLink = existing.get();

			if (!existingLink.getCustomerId().equals(customer.getId())) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 다른 고객에게 연결된 외부 회원입니다.");
			}

			return MemberLinkResponse.from(existingLink, customer.getCustomerRef());
		}

		OffsetDateTime now = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);

		LocalDateTime nowUtc = now.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		ExternalMemberLink link = new ExternalMemberLink(customer.getId(), serviceCode, request.externalMemberId(),
			nowUtc);

		ExternalMemberLink savedLink = links.saveAndFlush(link);

		return MemberLinkResponse.from(savedLink, customer.getCustomerRef());
	}

	private ResponseStatusException customerNotMatched() {
		return new ResponseStatusException(HttpStatus.NOT_FOUND, "일치하는 원뱅킹 고객을 찾을 수 없습니다.");
	}
}