package com.wonday.wonbankapi.customer.crypto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.jspecify.annotations.NullMarked;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.wonday.wonbankapi.account.entity.BankCryptoKeyRegistry;
import com.wonday.wonbankapi.account.repository.BankCryptoKeyRegistryRepository;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;

@Component
@Lazy(false)
@NullMarked
@DependsOnDatabaseInitialization
public class CustomerIdentityHmacKeyGuard implements InitializingBean {

	private static final String KEY_PURPOSE = "CUSTOMER_IDENTITY_HMAC";
	private static final int MAX_ATTEMPTS = 2;

	private final BankCryptoKeyRegistryRepository keyRegistry;
	private final BankCustomerRepository customers;
	private final CustomerIdentityCrypto crypto;
	private final Clock clock;
	private final TransactionTemplate transaction;

	public CustomerIdentityHmacKeyGuard(BankCryptoKeyRegistryRepository keyRegistry, BankCustomerRepository customers,
		CustomerIdentityCrypto crypto, Clock clock, PlatformTransactionManager transactionManager) {
		this.keyRegistry = keyRegistry;
		this.customers = customers;
		this.crypto = crypto;
		this.clock = clock;

		this.transaction = new TransactionTemplate(transactionManager);

		this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

		this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
	}

	@Override
	public void afterPropertiesSet() {
		String currentVerification = crypto.hmacKeyVerificationValue();

		for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
			try {
				transaction.executeWithoutResult(status -> registerOrVerify(currentVerification));

				return;
			} catch (DataIntegrityViolationException exception) {
				if (attempt == MAX_ATTEMPTS - 1) {
					throw exception;
				}
			}
		}
	}

	private void registerOrVerify(String currentVerification) {
		Optional<BankCryptoKeyRegistry> registered = keyRegistry.findByPurpose(KEY_PURPOSE);

		if (registered.isPresent()) {
			verify(currentVerification, registered.get().getVerificationValue());

			return;
		}

		if (customers.existsByIdentityHmacIsNotNull()) {
			// 다른 인스턴스가 그사이에 최초 등록했는지 재확인한다.
			BankCryptoKeyRegistry latestRegistration = keyRegistry.findByPurpose(KEY_PURPOSE)
				.orElseThrow(
					() -> new IllegalStateException("기존 고객 식별번호가 있지만 키 검증값이 없습니다. " + "기존 식별번호 키 확인 및 초기 등록이 필요합니다."));

			verify(currentVerification, latestRegistration.getVerificationValue());

			return;
		}

		OffsetDateTime now = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);

		LocalDateTime nowUtc = now.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		keyRegistry.saveAndFlush(new BankCryptoKeyRegistry(KEY_PURPOSE, currentVerification, nowUtc));
	}

	private static void verify(String currentVerification, String registeredVerification) {
		boolean matches = MessageDigest.isEqual(currentVerification.getBytes(StandardCharsets.US_ASCII),
			registeredVerification.getBytes(StandardCharsets.US_ASCII));

		if (!matches) {
			throw new IllegalStateException("DB에 등록된 고객 식별번호 HMAC 키와 현재 설정이 다릅니다. " + "기존 키 설정을 확인해 주세요.");
		}
	}
}