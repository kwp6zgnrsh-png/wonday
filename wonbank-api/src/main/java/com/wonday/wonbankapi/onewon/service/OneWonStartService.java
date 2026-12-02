package com.wonday.wonbankapi.onewon.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.customer.crypto.CustomerIdentityCrypto;
import com.wonday.wonbankapi.customer.entity.BankCustomer.IdentityType;
import com.wonday.wonbankapi.idempotency.dto.IdempotencyResponse;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.idempotency.service.IdempotencyService;
import com.wonday.wonbankapi.memberlink.entity.ExternalMemberLink.ServiceCode;
import com.wonday.wonbankapi.onewon.dto.OneWonStartRequest;
import com.wonday.wonbankapi.onewon.dto.OneWonStartResponse;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.ObjectMapper;

@Service
@RequiredArgsConstructor
public class OneWonStartService {

	public static final String OPERATION = "ONE_WON_START";

	private static final String FINGERPRINT_VERSION = "wonbank:idempotency:one-won-start:v1";

	private final CustomerIdentityCrypto identityCrypto;
	private final AccountNumberCrypto accountCrypto;
	private final IdempotencyService idempotencyService;
	private final OneWonStartProcessor processor;
	private final ObjectMapper objectMapper;

	public IdempotencyResponse start(ServiceCode serviceCode, String requestKey, OneWonStartRequest request) {
		Objects.requireNonNull(serviceCode, "호출 서비스가 필요합니다.");
		Objects.requireNonNull(request, "인증 요청이 필요합니다.");

		ClientService clientService = ClientService.valueOf(serviceCode.name());

		IdentityType identityType = switch (request.nationalityType()) {
			case DOMESTIC -> IdentityType.RESIDENT_REGISTRATION_NUMBER;
			case FOREIGN -> IdentityType.FOREIGN_REGISTRATION_NUMBER;
		};

		String identityHmac = identityCrypto.fingerprint(identityType, request.identityNumber());

		String accountNumberHmac = accountCrypto.fingerprint(request.bankCode(),
			request.accountNumber().replace("-", ""));

		String fingerprint = calculateFingerprint(clientService, request, identityHmac, accountNumberHmac);

		return idempotencyService.execute(clientService, OPERATION, requestKey, fingerprint, requestId -> {
			OneWonStartResponse response = processor.start(requestId, serviceCode, request, identityType, identityHmac,
				accountNumberHmac);

			return new IdempotencyResponse(HttpStatus.CREATED.value(), objectMapper.writeValueAsString(response));
		});
	}

	private String calculateFingerprint(ClientService clientService, OneWonStartRequest request, String identityHmac,
		String accountNumberHmac) {
		MessageDigest digest = sha256();

		updateField(digest, FINGERPRINT_VERSION);
		updateField(digest, clientService.name());
		updateField(digest, OPERATION);
		updateField(digest, request.externalMemberId());
		updateField(digest, request.name().strip());
		updateField(digest, request.nationalityType().name());
		updateField(digest, request.phone());
		updateField(digest, request.bankCode());
		updateField(digest, identityHmac);
		updateField(digest, accountNumberHmac);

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