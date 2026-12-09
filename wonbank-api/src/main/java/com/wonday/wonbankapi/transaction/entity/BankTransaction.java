package com.wonday.wonbankapi.transaction.entity;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "bank_transaction")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BankTransaction {

	public enum TransactionType {
		TRANSFER, SALARY, PREMIUM, CLAIM_PAYOUT, REWARD, REFUND, ONE_WON_VERIFICATION, MOCK_FUNDING, FX_EXCHANGE
	}

	public enum Status {
		REQUESTED, PROCESSING, SUCCEEDED, FAILED
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "transaction_ref", nullable = false, length = 36, columnDefinition = "char(36)")
	private String transactionRef;

	@Enumerated(EnumType.STRING)
	@Column(name = "client_service", nullable = false, length = 16)
	private ClientService clientService;

	@Enumerated(EnumType.STRING)
	@Column(name = "transaction_type", nullable = false, length = 24)
	private TransactionType transactionType;

	@Column(name = "business_reference", nullable = false, length = 100)
	private String businessReference;

	@Column(name = "source_account_id")
	private Long sourceAccountId;

	@Column(name = "destination_account_id", nullable = false)
	private Long destinationAccountId;

	@Column(name = "debit_grant_id")
	private Long debitGrantId;

	@Column(nullable = false, length = 3, columnDefinition = "char(3)")
	private String currency;

	@Column(nullable = false)
	private long amount;

    @Column(name = "destination_currency", nullable = false, length = 3, columnDefinition = "char(3)")
    private String destinationCurrency = "KRW";

    @Column(name = "destination_amount")
    private Long destinationAmount;

    @Column(name = "exchange_quote_ref", length = 36, columnDefinition = "char(36)")
    private String exchangeQuoteRef;

    public String getCreditCurrency() { return transactionType == TransactionType.FX_EXCHANGE ? destinationCurrency : currency; }
    public long getCreditAmount() { return transactionType == TransactionType.FX_EXCHANGE ? Objects.requireNonNull(destinationAmount) : amount; }

    public static BankTransaction requestUsdTransfer(String ref, Long source, Long destination, long cents,
        String name, LocalDateTime now) {
        BankTransaction tx = requestTransfer(ref, source, destination, cents, name, now);
        tx.businessReference = "fx:transfer:" + ref;
        tx.currency = "USD";
        tx.destinationCurrency = "USD";
        return tx;
    }

    public static BankTransaction requestExchange(String ref, String quoteRef, Long source, Long destination,
        String sourceCurrency, long debit, String targetCurrency, long credit, LocalDateTime now) {
        if (!("KRW".equals(sourceCurrency) && "USD".equals(targetCurrency)
            || "USD".equals(sourceCurrency) && "KRW".equals(targetCurrency)) || credit <= 0) {
            throw new IllegalArgumentException("KRW와 USD 간 환전만 지원합니다.");
        }
        String quote = UUID.fromString(quoteRef).toString();
        if (!quote.equals(quoteRef)) throw new IllegalArgumentException("환율 견적 참조값이 올바르지 않습니다.");
        BankTransaction tx = requestTransfer(ref, source, destination, debit, "원뱅킹 환전", now);
        tx.businessReference = "fx:exchange:" + ref;
        tx.transactionType = TransactionType.FX_EXCHANGE;
        tx.currency = sourceCurrency;
        tx.destinationCurrency = targetCurrency;
        tx.destinationAmount = credit;
        tx.exchangeQuoteRef = quote;
        return tx;
    }


	@Column(name = "honey_amount", nullable = false)
	private long honeyAmount;

	@Column(name = "honey_funding_account_id")
	private Long honeyFundingAccountId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private Status status;

	@Column(name = "failure_code", length = 64)
	private String failureCode;

	@Column(name = "reversal_of_transaction_id")
	private Long reversalOfTransactionId;

	@Column(name = "depositor_name", length = 100)
	private String depositorName;

	@Column(name = "requested_at", nullable = false)
	private LocalDateTime requestedAt;

	@Column(name = "completed_at")
	private LocalDateTime completedAt;

	@Column(name = "credit_grant_id")
	private Long creditGrantId;

	public static BankTransaction requestOneWonVerification(ClientService clientService, String verificationRef,
		Long sourceAccountId, Long destinationAccountId, String depositorName, LocalDateTime nowUtc) {
		Objects.requireNonNull(clientService, "호출 서비스가 필요합니다.");

		if (sourceAccountId == null || sourceAccountId <= 0 || destinationAccountId == null
			|| destinationAccountId <= 0) {
			throw new IllegalArgumentException("유효한 출금·입금 계좌 ID가 필요합니다.");
		}

		if (sourceAccountId.equals(destinationAccountId)) {
			throw new IllegalArgumentException("출금 계좌와 입금 계좌는 달라야 합니다.");
		}

		if (verificationRef == null) {
			throw new IllegalArgumentException("인증 참조값이 필요합니다.");
		}

		String canonicalRef = UUID.fromString(verificationRef).toString();

		if (!canonicalRef.equalsIgnoreCase(verificationRef)) {
			throw new IllegalArgumentException("인증 참조값은 UUID 형식이어야 합니다.");
		}

		if (depositorName == null || !depositorName.matches("원뱅킹[0-9]{6}")) {
			throw new IllegalArgumentException("입금자명은 원뱅킹과 인증번호 6자리로 구성해야 합니다.");
		}

		BankTransaction transaction = new BankTransaction();

		transaction.transactionRef = UUID.randomUUID().toString();
		transaction.clientService = clientService;
		transaction.transactionType = TransactionType.ONE_WON_VERIFICATION;
		transaction.businessReference = canonicalRef;
		transaction.sourceAccountId = sourceAccountId;
		transaction.destinationAccountId = destinationAccountId;
		transaction.currency = "KRW";
		transaction.amount = 1L;
		transaction.status = Status.REQUESTED;
		transaction.depositorName = depositorName;
		transaction.requestedAt = normalizeTime(nowUtc);

		return transaction;
	}

	public void markProcessing() {
		if (status != Status.REQUESTED) {
			throw new IllegalStateException("요청 상태의 거래만 처리 중으로 변경할 수 있습니다.");
		}

		status = Status.PROCESSING;
	}

	public void succeed(LocalDateTime nowUtc) {
		requireUnfinished();

		LocalDateTime completionTime = validateCompletionTime(nowUtc);

		completedAt = completionTime;
		status = Status.SUCCEEDED;
	}

	public void fail(String failureCode, LocalDateTime nowUtc) {
		requireUnfinished();

		if (failureCode == null || !failureCode.matches("[\\x21-\\x7E]{1,64}")) {
			throw new IllegalArgumentException("실패 코드는 공백 없는 ASCII 문자 1~64자여야 합니다.");
		}

		LocalDateTime completionTime = validateCompletionTime(nowUtc);

		this.failureCode = failureCode;
		completedAt = completionTime;
		status = Status.FAILED;
	}

	public static BankTransaction requestMockFunding(String fundingRef, Long destinationAccountId, long amount,
		LocalDateTime nowUtc) {
		if (fundingRef == null) {
			throw new IllegalArgumentException("모의 자금 공급 참조값이 필요합니다.");
		}

		String canonicalRef = UUID.fromString(fundingRef).toString();

		if (!canonicalRef.equalsIgnoreCase(fundingRef)) {
			throw new IllegalArgumentException("모의 자금 공급 참조값은 UUID 형식이어야 합니다.");
		}

		if (destinationAccountId == null || destinationAccountId <= 0) {
			throw new IllegalArgumentException("유효한 입금 계좌 ID가 필요합니다.");
		}

		if (amount <= 0) {
			throw new IllegalArgumentException("공급 금액은 0보다 커야 합니다.");
		}

		BankTransaction transaction = new BankTransaction();

		transaction.transactionRef = UUID.randomUUID().toString();
		transaction.clientService = ClientService.WONBANK;
		transaction.transactionType = TransactionType.MOCK_FUNDING;
		transaction.businessReference = canonicalRef;
		transaction.sourceAccountId = null;
		transaction.destinationAccountId = destinationAccountId;
		transaction.currency = "KRW";
		transaction.amount = amount;
		transaction.status = Status.REQUESTED;
		transaction.depositorName = "모의 자금 공급";
		transaction.requestedAt = normalizeTime(nowUtc);

		return transaction;
	}

	public static BankTransaction requestTransfer(String transferRef, Long sourceAccountId, Long destinationAccountId,
		long amount, String depositorName, LocalDateTime nowUtc) {
		if (transferRef == null || transferRef.isBlank()) {
			throw new IllegalArgumentException("이체 참조값이 필요합니다.");
		}

		String canonicalRef = UUID.fromString(transferRef).toString();

		if (!canonicalRef.equalsIgnoreCase(transferRef)) {
			throw new IllegalArgumentException("이체 참조값은 UUID 형식이어야 합니다.");
		}

		if (sourceAccountId == null || sourceAccountId <= 0 || destinationAccountId == null
			|| destinationAccountId <= 0) {
			throw new IllegalArgumentException("유효한 출금·입금 계좌 ID가 필요합니다.");
		}

		if (sourceAccountId.equals(destinationAccountId)) {
			throw new IllegalArgumentException("출금 계좌와 입금 계좌는 달라야 합니다.");
		}

		if (amount <= 0) {
			throw new IllegalArgumentException("이체 금액은 0보다 커야 합니다.");
		}

		if (depositorName == null || depositorName.isBlank()) {
			throw new IllegalArgumentException("입금자명이 필요합니다.");
		}

		String normalizedName = depositorName.strip();

		if (normalizedName.length() > 100) {
			throw new IllegalArgumentException("입금자명은 100자 이하여야 합니다.");
		}

		BankTransaction transaction = new BankTransaction();

		transaction.transactionRef = UUID.randomUUID().toString();
		transaction.clientService = ClientService.WONBANK;
		transaction.transactionType = TransactionType.TRANSFER;
		transaction.businessReference = canonicalRef;
		transaction.sourceAccountId = sourceAccountId;
		transaction.destinationAccountId = destinationAccountId;
		transaction.currency = "KRW";
		transaction.amount = amount;
		transaction.status = Status.REQUESTED;
		transaction.depositorName = normalizedName;
		transaction.requestedAt = normalizeTime(nowUtc);

		return transaction;
	}

	public static BankTransaction requestPremiumPayment(long contractId, long installmentNumber, Long sourceAccountId,
		Long destinationAccountId, Long debitGrantId, long amount, String depositorName, LocalDateTime nowUtc) {
		if (contractId <= 0 || installmentNumber <= 0) {
			throw new IllegalArgumentException("보험 계약 ID와 납부 회차는 양수여야 합니다.");
		}

		if (sourceAccountId == null || sourceAccountId <= 0 || destinationAccountId == null
			|| destinationAccountId <= 0) {
			throw new IllegalArgumentException("유효한 출금·입금 계좌 ID가 필요합니다.");
		}

		if (sourceAccountId.equals(destinationAccountId)) {
			throw new IllegalArgumentException("출금 계좌와 입금 계좌는 달라야 합니다.");
		}

		if (debitGrantId == null || debitGrantId <= 0) {
			throw new IllegalArgumentException("보험료 출금 동의 ID가 필요합니다.");
		}

		if (amount <= 0) {
			throw new IllegalArgumentException("보험료는 0보다 커야 합니다.");
		}

		if (depositorName == null || depositorName.isBlank()) {
			throw new IllegalArgumentException("입금자명이 필요합니다.");
		}

		String normalizedName = depositorName.strip();

		if (normalizedName.length() > 100) {
			throw new IllegalArgumentException("입금자명은 100자 이하여야 합니다.");
		}

		BankTransaction transaction = new BankTransaction();

		transaction.transactionRef = UUID.randomUUID().toString();
		transaction.clientService = ClientService.INSURANCE;
		transaction.transactionType = TransactionType.PREMIUM;

		transaction.businessReference = "premium:" + contractId + ":" + installmentNumber;

		transaction.sourceAccountId = sourceAccountId;
		transaction.destinationAccountId = destinationAccountId;
		transaction.debitGrantId = debitGrantId;
		transaction.currency = "KRW";
		transaction.amount = amount;
		transaction.status = Status.REQUESTED;
		transaction.depositorName = normalizedName;
		transaction.requestedAt = normalizeTime(nowUtc);

		return transaction;
	}

	public void useHoney(long honeyAmount, Long fundingAccountId) {
		if (id != null || status != Status.REQUESTED || transactionType != TransactionType.PREMIUM
			|| this.honeyAmount != 0 || honeyAmount <= 0 || honeyAmount > amount
			|| fundingAccountId == null || fundingAccountId <= 0
			|| fundingAccountId.equals(sourceAccountId) || fundingAccountId.equals(destinationAccountId)) {
			throw new IllegalArgumentException("꿀머니 수납 구성은 새 보험료 거래에만 지정할 수 있습니다.");
		}
		this.honeyAmount = honeyAmount;
		this.honeyFundingAccountId = fundingAccountId;
	}

	public long getCashAmount() {
		return amount - honeyAmount;
	}

	public static BankTransaction requestClaimPayout(
		long payoutId,
		Long sourceAccountId,
		Long destinationAccountId,
		Long creditGrantId,
		long amount,
		String depositorName,
		LocalDateTime nowUtc
	) {
		if (payoutId <= 0) {
			throw new IllegalArgumentException(
				"보험금 지급 건 ID는 양수여야 합니다."
			);
		}

		if (sourceAccountId == null || sourceAccountId <= 0
			|| destinationAccountId == null || destinationAccountId <= 0) {
			throw new IllegalArgumentException(
				"유효한 출금·입금 계좌 ID가 필요합니다."
			);
		}

		if (sourceAccountId.equals(destinationAccountId)) {
			throw new IllegalArgumentException(
				"출금 계좌와 입금 계좌는 달라야 합니다."
			);
		}

		if (creditGrantId == null || creditGrantId <= 0) {
			throw new IllegalArgumentException(
				"보험금 수령 동의 ID가 필요합니다."
			);
		}

		if (amount <= 0) {
			throw new IllegalArgumentException(
				"보험금은 0보다 커야 합니다."
			);
		}

		if (depositorName == null || depositorName.isBlank()) {
			throw new IllegalArgumentException(
				"입금자명이 필요합니다."
			);
		}

		String normalizedName = depositorName.strip();

		if (normalizedName.length() > 100) {
			throw new IllegalArgumentException(
				"입금자명은 100자 이하여야 합니다."
			);
		}

		BankTransaction transaction = new BankTransaction();

		transaction.transactionRef = UUID.randomUUID().toString();
		transaction.clientService = ClientService.INSURANCE;
		transaction.transactionType = TransactionType.CLAIM_PAYOUT;
		transaction.businessReference = "claim-payout:" + payoutId;
		transaction.sourceAccountId = sourceAccountId;
		transaction.destinationAccountId = destinationAccountId;
		transaction.creditGrantId = creditGrantId;
		transaction.currency = "KRW";
		transaction.amount = amount;
		transaction.status = Status.REQUESTED;
		transaction.depositorName = normalizedName;
		transaction.requestedAt = normalizeTime(nowUtc);

		return transaction;
	}

	public static BankTransaction requestSalaryPayment(
		long workAssignmentId,
		Long sourceAccountId,
		Long destinationAccountId,
		Long debitGrantId,
		Long creditGrantId,
		long amount,
		String depositorName,
		LocalDateTime nowUtc
	) {
		if (workAssignmentId <= 0) {
			throw new IllegalArgumentException(
				"근로배정 ID는 양수여야 합니다."
			);
		}

		if (sourceAccountId == null || sourceAccountId <= 0
			|| destinationAccountId == null || destinationAccountId <= 0) {
			throw new IllegalArgumentException(
				"유효한 출금·입금 계좌 ID가 필요합니다."
			);
		}

		if (sourceAccountId.equals(destinationAccountId)) {
			throw new IllegalArgumentException(
				"출금 계좌와 입금 계좌는 달라야 합니다."
			);
		}

		if (debitGrantId == null || debitGrantId <= 0
			|| creditGrantId == null || creditGrantId <= 0) {
			throw new IllegalArgumentException(
				"출금 동의와 수령 동의 ID가 필요합니다."
			);
		}

		if (debitGrantId.equals(creditGrantId)) {
			throw new IllegalArgumentException(
				"출금 동의와 수령 동의는 달라야 합니다."
			);
		}

		if (amount <= 0) {
			throw new IllegalArgumentException(
				"급여는 0보다 커야 합니다."
			);
		}

		if (depositorName == null || depositorName.isBlank()) {
			throw new IllegalArgumentException(
				"입금자명이 필요합니다."
			);
		}

		String normalizedName = depositorName.strip();

		if (normalizedName.length() > 100) {
			throw new IllegalArgumentException(
				"입금자명은 100자 이하여야 합니다."
			);
		}

		BankTransaction transaction = new BankTransaction();

		transaction.transactionRef = UUID.randomUUID().toString();
		transaction.clientService = ClientService.FARM;
		transaction.transactionType = TransactionType.SALARY;
		transaction.businessReference = "salary:" + workAssignmentId;
		transaction.sourceAccountId = sourceAccountId;
		transaction.destinationAccountId = destinationAccountId;
		transaction.debitGrantId = debitGrantId;
		transaction.creditGrantId = creditGrantId;
		transaction.currency = "KRW";
		transaction.amount = amount;
		transaction.status = Status.REQUESTED;
		transaction.depositorName = normalizedName;
		transaction.requestedAt = normalizeTime(nowUtc);

		return transaction;
	}

	private void requireUnfinished() {
		if (status != Status.REQUESTED && status != Status.PROCESSING) {
			throw new IllegalStateException("이미 종료된 거래입니다.");
		}
	}

	private LocalDateTime validateCompletionTime(LocalDateTime nowUtc) {
		LocalDateTime completionTime = normalizeTime(nowUtc);

		if (completionTime.isBefore(requestedAt)) {
			throw new IllegalArgumentException("거래 완료 시각은 요청 시각보다 빠를 수 없습니다.");
		}

		return completionTime;
	}

	private static LocalDateTime normalizeTime(LocalDateTime time) {
		return Objects.requireNonNull(time, "거래 시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);
	}
}