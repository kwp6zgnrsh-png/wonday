package com.wonday.wonbankapi.account.crypto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.NullMarked;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.wonday.wonbankapi.account.entity.BankCryptoKeyRegistry;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.repository.BankAccountRepository.KeyVerificationRow;
import com.wonday.wonbankapi.account.repository.BankCryptoKeyRegistryRepository;

@Component
@Lazy(false)
@NullMarked
@DependsOnDatabaseInitialization
public class AccountHmacKeyGuard implements InitializingBean {

	private static final String KEY_PURPOSE = "ACCOUNT_NUMBER_HMAC";
	private static final int MAX_ATTEMPTS = 2;
	private static final int BATCH_SIZE = 500;

	private final BankCryptoKeyRegistryRepository keyRegistry;
	private final BankAccountRepository accounts;
	private final AccountNumberCrypto crypto;
	private final Clock clock;
	private final boolean initializeExistingKey;
	private final TransactionTemplate transaction;

	public AccountHmacKeyGuard(BankCryptoKeyRegistryRepository keyRegistry, BankAccountRepository accounts,
		AccountNumberCrypto crypto, Clock clock, PlatformTransactionManager transactionManager,
		@Value("${wonbank.account.initialize-existing-key:false}") boolean initializeExistingKey) {
		this.keyRegistry = keyRegistry;
		this.accounts = accounts;
		this.crypto = crypto;
		this.clock = clock;
		this.initializeExistingKey = initializeExistingKey;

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

		if (accounts.count() > 0) {
			// 최초 조회 이후 다른 인스턴스가 등록했는지 재확인한다.
			Optional<BankCryptoKeyRegistry> latestRegistration = keyRegistry.findByPurpose(KEY_PURPOSE);

			if (latestRegistration.isPresent()) {
				verify(currentVerification, latestRegistration.get().getVerificationValue());

				return;
			}

			if (!initializeExistingKey) {
				throw new IllegalStateException("기존 계좌가 있지만 HMAC 키 검증값이 없습니다. " + "기존 계좌 키의 초기 등록 절차가 필요합니다.");
			}

			verifyExistingAccounts();
		}

		OffsetDateTime now = OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);

		LocalDateTime nowUtc = now.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();

		BankCryptoKeyRegistry registration = new BankCryptoKeyRegistry(KEY_PURPOSE, currentVerification, nowUtc);

		keyRegistry.saveAndFlush(registration);
	}

	private void verifyExistingAccounts() {
		long afterId = 0L;
		long verifiedCount = 0L;

		PageRequest batch = PageRequest.of(0, BATCH_SIZE);

		while (true) {
			List<KeyVerificationRow> rows = accounts.findForKeyVerification(afterId, batch);

			if (rows.isEmpty()) {
				break;
			}

			for (KeyVerificationRow row : rows) {
				String accountNumber = crypto.decrypt(row.getBankCode(), row.getAccountNumberCiphertext());

				String calculatedHmac = crypto.fingerprint(row.getBankCode(), accountNumber);

				if (!matches(calculatedHmac, row.getAccountNumberHmac())) {
					throw new IllegalStateException("기존 계좌의 HMAC 검증에 실패했습니다. " + "기존 키 설정과 저장 데이터를 확인해 주세요.");
				}

				afterId = row.getId();
				verifiedCount++;
			}
		}

		if (verifiedCount == 0L) {
			throw new IllegalStateException("초기 등록 중 기존 계좌를 확인할 수 없습니다. " + "계좌 쓰기 작업이 중단되어 있는지 확인해 주세요.");
		}
	}

	private static void verify(String currentVerification, String registeredVerification) {
		if (!matches(currentVerification, registeredVerification)) {
			throw new IllegalStateException("DB에 등록된 계좌 HMAC 키와 현재 설정이 다릅니다. " + "기존 키 설정을 확인해 주세요.");
		}
	}

	private static boolean matches(String calculatedValue, String storedValue) {
		return MessageDigest.isEqual(calculatedValue.getBytes(StandardCharsets.US_ASCII),
			storedValue.getBytes(StandardCharsets.US_ASCII));
	}
}