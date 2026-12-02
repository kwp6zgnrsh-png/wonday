package com.wonday.wonbankapi.customer.service;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.crypto.CustomerIdentityCrypto;
import com.wonday.wonbankapi.customer.dto.SignupRequest;
import com.wonday.wonbankapi.customer.dto.SignupResponse;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.IdentityType;
import com.wonday.wonbankapi.customer.exception.IdentityAlreadyRegisteredException;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CustomerSignupService {

	private final BankCustomerRepository customers;
	private final PasswordEncoder passwordEncoder;
	private final Clock clock;
	private final CustomerIdentityCrypto identityCrypto;

	@Transactional
	public SignupResponse signup(SignupRequest request) {
		if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "비밀번호는 UTF-8 기준 72바이트 이하여야 합니다.");
		}

		if (customers.existsByLoginId(request.loginId())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용 중인 아이디입니다.");
		}

		IdentityType identityType = switch (request.nationalityType()) {
			case DOMESTIC -> IdentityType.RESIDENT_REGISTRATION_NUMBER;
			case FOREIGN -> IdentityType.FOREIGN_REGISTRATION_NUMBER;
		};

		String identityHmac = fingerprint(identityType, request.identityNumber());

		if (customers.existsByIdentityHmac(identityHmac)) {
			throw new IdentityAlreadyRegisteredException();
		}

		OffsetDateTime now = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);

		LocalDateTime nowUtc = now.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		BankCustomer customer = new BankCustomer(request.loginId(), passwordEncoder.encode(request.password()),
			request.name().strip(), request.phone(), request.nationalityType(), nowUtc);

		String identityCiphertext = identityCrypto.encrypt(customer.getCustomerRef(), customer.getIdentityType(),
			request.identityNumber());

		customer.registerIdentity(identityCiphertext, identityHmac, nowUtc);

		BankCustomer savedCustomer = customers.saveAndFlush(customer);

		return SignupResponse.from(savedCustomer);
	}

	private String fingerprint(IdentityType identityType, String identityNumber) {
		try {
			return identityCrypto.fingerprint(identityType, identityNumber);
		} catch (IllegalArgumentException exception) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "식별번호 입력 형식을 확인해 주세요.");
		}
	}
}