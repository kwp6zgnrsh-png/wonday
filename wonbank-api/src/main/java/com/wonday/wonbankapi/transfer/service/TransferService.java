package com.wonday.wonbankapi.transfer.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerType;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.transfer.dto.TransferRequest;
import com.wonday.wonbankapi.transfer.dto.TransferResponse;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class TransferService {

	public static final String OPERATION = "ACCOUNT_TRANSFER";

	private static final String FINGERPRINT_VERSION = "wonbank:idempotency:account-transfer:v1";

	private final BankCustomerRepository customers;
	private final AccountNumberCrypto accountCrypto;
	private final IdempotencyService idempotencyService;
	private final TransferProcessor processor;
	private final ObjectMapper objectMapper;

	public IdempotencyResponse transfer(Long customerId, TransferRequest request) {
		// 기존 성공 응답을 재조회하는 요청도 현재 고객 상태를 확인한다.
		requireCustomer(customerId);

		Objects.requireNonNull(request, "이체 요청이 필요합니다.");

		String destinationHmac = destinationFingerprint(request);

		String fingerprint = calculateFingerprint(customerId, request, destinationHmac);

		return idempotencyService.execute(ClientService.WONBANK, OPERATION, request.transferRef(), fingerprint,
			requestId -> {
				TransferResponse response = processor.process(customerId, request);

				// 직렬화 실패도 트랜잭션 밖으로 전달하여 함께 롤백한다.
				String payload = objectMapper.writeValueAsString(response);

				return new IdempotencyResponse(HttpStatus.OK.value(), payload);
			});
	}

	private void requireCustomer(Long customerId) {
		if (customerId == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
		}

		BankCustomer customer = customers.findById(customerId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."));

		if (customer.getStatus() != CustomerStatus.ACTIVE || customer.getCustomerType() != CustomerType.INDIVIDUAL) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이체를 요청할 수 없는 고객 상태입니다.");
		}
	}

	private String destinationFingerprint(TransferRequest request) {
		try {
			return accountCrypto.fingerprint(request.destinationBankCode(), request.destinationAccountNumber());
		} catch (IllegalArgumentException exception) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "입금 계좌번호 형식을 확인해 주세요.");
		}
	}

	private String calculateFingerprint(Long customerId, TransferRequest request, String destinationHmac) {
		MessageDigest digest = sha256();

		updateField(digest, FINGERPRINT_VERSION);
		updateField(digest, ClientService.WONBANK.name());
		updateField(digest, OPERATION);
		updateField(digest, customerId.toString());
		updateField(digest, request.transferRef());
		updateField(digest, request.sourceAccountRef());
		updateField(digest, request.destinationBankCode());
		updateField(digest, destinationHmac);
		updateField(digest, Long.toString(request.amount()));
		updateField(digest, "KRW");

		return HexFormat.of().formatHex(digest.digest());
	}

	private void updateField(MessageDigest digest, String value) {
		byte[] bytes = value.getBytes(StandardCharsets.UTF_8);

		byte[] length = ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array();

		digest.update(length);
		digest.update(bytes);
	}

	private MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256을 사용할 수 없습니다.", exception);
		}
	}
}