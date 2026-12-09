package com.wonday.wonbankapi.fx;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.account.service.AccountNumberGenerator;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.exchange.ExchangeRateService;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.repository.BankEntryRepository;
import com.wonday.wonbankapi.transaction.repository.BankTransactionRepository;
import static com.wonday.wonbankapi.fx.FxDtos.*;

@Service
public class FxProcessor {
    private final FxAccess access;
    private final BankCustomerRepository customers;
    private final BankAccountRepository accounts;
    private final AccountNumberGenerator numbers;
    private final AccountNumberCrypto crypto;
    private final FxQuoteRepository quotes;
    private final BankTransactionRepository transactions;
    private final BankEntryRepository entries;
    private final TransactionOutboxService outbox;
    private final Clock clock;
    private final String bankCode;
    public FxProcessor(FxAccess access, BankCustomerRepository customers, BankAccountRepository accounts, AccountNumberGenerator numbers,
        AccountNumberCrypto crypto, FxQuoteRepository quotes, BankTransactionRepository transactions, BankEntryRepository entries,
        TransactionOutboxService outbox, Clock clock, @Value("${wonbank.account.bank-code}") String bankCode) {
        this.access = access; this.customers = customers; this.accounts = accounts; this.numbers = numbers; this.crypto = crypto;
        this.quotes = quotes; this.transactions = transactions; this.entries = entries; this.outbox = outbox; this.clock = clock; this.bankCode = bankCode;
    }
    @Transactional(propagation = Propagation.MANDATORY)
    public OpenResponse open(Long customerId, String requestRef) {
        BankCustomer customer = customers.findForAccountGrantById(customerId).orElseThrow(FxProcessor::notFound);
        access.requireEligible(customer);
        BankAccount account = accounts.findAllByCustomerIdOrderByIdDesc(customerId).stream()
            .filter(a -> "USD".equals(a.getCurrency()) && a.getStatus() != BankAccount.AccountStatus.CLOSED).findFirst().orElse(null);
        if (account == null) {
            String number = numbers.generate(AccountNumberGenerator.DepositType.SAVINGS_DEPOSIT);
            account = accounts.saveAndFlush(BankAccount.openUsdAccount(customer, bankCode, crypto.encrypt(bankCode, number),
                crypto.fingerprint(bankCode, number), number.substring(9), now()));
        }
        return new OpenResponse(requestRef, account.getAccountRef(), bankCode, "****-***-**" + account.getLastFour(), "USD");
    }
    @Transactional
    public QuoteResponse quote(Long customerId, QuoteRequest request, ExchangeRateService.Rate rate) {
        access.requireForeign(customerId);
        BankAccount source = owned(customerId, request.sourceAccountRef());
        BankAccount destination = owned(customerId, request.destinationAccountRef());
        validate(source); validate(destination);
        if (source.getId().equals(destination.getId()) || source.getCurrency().equals(destination.getCurrency())) {
            throw new FxException(400, "FX_INVALID_PAIR", "본인 원화 계좌와 USD 계좌를 선택해 주세요.");
        }
        long debit = FxMoney.minor(request.amount(), source.getCurrency());
        FxQuote quote = FxQuote.issue(customerId, source, destination, debit, rate.krwPerUnit(), rate.asOf(), now());
        validateBalances(source, destination, debit, quote.getCreditAmount());
        quotes.saveAndFlush(quote);
        return new QuoteResponse(quote.getQuoteRef(), source.getAccountRef(), destination.getAccountRef(), source.getCurrency(), destination.getCurrency(),
            FxMoney.display(debit, source.getCurrency()), FxMoney.display(quote.getCreditAmount(), destination.getCurrency()),
            quote.getKrwPerUsd().toPlainString(), quote.getRateDate(), quote.getExpiresAt().atOffset(ZoneOffset.UTC), "0");
    }
    @Transactional(propagation = Propagation.MANDATORY)
    public OperationResponse exchange(Long customerId, ExchangeRequest request) {
        access.requireForeign(customerId);
        FxQuote q = quotes.findForExecutionByQuoteRefAndCustomerId(request.quoteRef(), customerId).orElseThrow(FxProcessor::notFound);
        BankAccount[] pair = lock(q.getSourceAccountId(), q.getDestinationAccountId());
        BankAccount source = pair[0], destination = pair[1];
        if (!Objects.equals(source.getCustomerId(), customerId) || !Objects.equals(destination.getCustomerId(), customerId)) throw notFound();
        validate(source); validate(destination);
        if (!source.getCurrency().equals(q.getSourceCurrency()) || !destination.getCurrency().equals(q.getDestinationCurrency())) throw notFound();
        q.consume(now());
        validateBalances(source, destination, q.getDebitAmount(), q.getCreditAmount());
        BankTransaction tx = BankTransaction.requestExchange(request.requestRef(), q.getQuoteRef(), source.getId(), destination.getId(),
            source.getCurrency(), q.getDebitAmount(), destination.getCurrency(), q.getCreditAmount(), now());
        return commit(request.requestRef(), "EXCHANGE", tx, source, destination);
    }
    @Transactional(propagation = Propagation.MANDATORY)
    public OperationResponse transfer(Long customerId, TransferRequest request) {
        BankCustomer sender = access.requireForeign(customerId);
        Long sourceId = accounts.findTargetByAccountRefAndCustomerId(request.sourceAccountRef(), customerId).orElseThrow(FxProcessor::notFound).getId();
        String hmac = crypto.fingerprint(bankCode, request.destinationAccountNumber());
        Long targetId = accounts.findTargetByBankCodeAndAccountNumberHmac(bankCode, hmac).orElseThrow(FxProcessor::rejected).getId();
        if (sourceId.equals(targetId)) throw rejected();
        BankAccount[] pair = lock(sourceId, targetId);
        BankAccount source = pair[0], destination = pair[1];
        if (!Objects.equals(source.getCustomerId(), customerId)) throw notFound();
        validate(source); validate(destination);
        if (!"USD".equals(source.getCurrency()) || !"USD".equals(destination.getCurrency())) throw rejected();
        BankCustomer recipient = customers.findById(destination.getCustomerId()).orElseThrow(FxProcessor::rejected);
        // A generic rejection does not reveal another customer's identity or nationality.
        if (recipient.getStatus() != BankCustomer.CustomerStatus.ACTIVE || recipient.getCustomerType() != BankCustomer.CustomerType.INDIVIDUAL
            || recipient.getNationalityType() != BankCustomer.NationalityType.FOREIGN) throw rejected();
        long cents = FxMoney.minor(request.amount(), "USD");
        validateBalances(source, destination, cents, cents);
        BankTransaction tx = BankTransaction.requestUsdTransfer(request.requestRef(), sourceId, targetId, cents, sender.getName(), now());
        return commit(request.requestRef(), "USD_TRANSFER", tx, source, destination);
    }
    private OperationResponse commit(String ref, String kind, BankTransaction transaction, BankAccount source, BankAccount destination) {
        BankTransaction tx = transactions.saveAndFlush(transaction);
        source.debit(tx.getAmount()); destination.credit(tx.getCreditAmount());
        tx.succeed(now()); transactions.saveAndFlush(tx);
        entries.saveAllAndFlush(List.of(BankEntry.debit(tx, tx.getCompletedAt()), BankEntry.credit(tx, tx.getCompletedAt())));
        outbox.recordSucceeded(tx);
        return new OperationResponse(ref, tx.getTransactionRef(), kind, source.getAccountRef(), destination.getLastFour(), source.getCurrency(), destination.getCurrency(),
            FxMoney.display(tx.getAmount(), source.getCurrency()), FxMoney.display(tx.getCreditAmount(), destination.getCurrency()), tx.getExchangeQuoteRef(), tx.getCompletedAt().atOffset(ZoneOffset.UTC));
    }
    private BankAccount owned(Long owner, String ref) { return accounts.findByAccountRefAndCustomerId(FxService.ref(ref), owner).orElseThrow(FxProcessor::notFound); }
    private BankAccount[] lock(Long sourceId, Long destinationId) {
        BankAccount first = accounts.findForBalanceChangeById(Math.min(sourceId, destinationId)).orElseThrow(FxProcessor::notFound);
        BankAccount second = accounts.findForBalanceChangeById(Math.max(sourceId, destinationId)).orElseThrow(FxProcessor::notFound);
        return sourceId < destinationId ? new BankAccount[] {first, second} : new BankAccount[] {second, first};
    }
    private void validate(BankAccount a) {
        if (a.getAccountType() != BankAccount.AccountType.CUSTOMER || a.getStatus() != BankAccount.AccountStatus.ACTIVE
            || !bankCode.equals(a.getBankCode()) || !("KRW".equals(a.getCurrency()) || "USD".equals(a.getCurrency()))) throw rejected();
    }
    private void validateBalances(BankAccount source, BankAccount destination, long debit, long credit) {
        if (source.getBalance() < debit) throw new FxException(409, "FX_INSUFFICIENT_BALANCE", "출금 가능 잔액이 부족합니다.");
        if (credit > FxMoney.MAX_MINOR - destination.getBalance()) throw new FxException(409, "FX_BALANCE_LIMIT", "받는 계좌의 잔액 한도를 초과합니다.");
    }
    private LocalDateTime now() { return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS); }
    static FxException notFound() { return new FxException(404, "FX_NOT_FOUND", "조회 가능한 계좌 또는 환율 견적이 없습니다."); }
    private static FxException rejected() { return new FxException(409, "FX_TRANSFER_REJECTED", "계좌 상태와 통화를 확인해 주세요. USD 계좌 간 이체만 지원합니다."); }
}
