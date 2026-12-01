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

import com.wonday.wonbankapi.customer.dto.SignupRequest;
import com.wonday.wonbankapi.customer.dto.SignupResponse;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class CustomerSignupService {

	private final BankCustomerRepository customers;
	private final PasswordEncoder passwordEncoder;
	private final Clock clock;

	@Transactional
	public SignupResponse signup(SignupRequest request) {

		// BCrypt 제한은 문자 수가 아니라 UTF-8 바이트 수다.
		if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "비밀번호는 UTF-8 기준 72바이트 이하여야 합니다.");
		}

		if (customers.existsByLoginId(request.loginId())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 사용 중인 아이디입니다.");
		}

		// 현재 시각은 GMT+9 Clock으로 계산한다.
		OffsetDateTime now = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);

		// 기존 V1의 UTC 저장 기준에 맞춰 같은 순간을 변환한다.
		LocalDateTime nowUtc = now.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		BankCustomer customer = new BankCustomer(request.loginId(), passwordEncoder.encode(request.password()),
			request.name().strip(),
			request.phone(), request.nationalityType(), nowUtc);

		// 동시 가입의 아이디 중복도 DB UNIQUE 제약으로 검사한다.
		return SignupResponse.from(customers.saveAndFlush(customer));
	}
}