package com.wonday.wonbankapi.fx;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.ObjectMapper;
import com.wonday.wonbankapi.support.*;
import com.wonday.wonbankapi.account.crypto.AccountNumberCrypto;
import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.account.repository.BankAccountRepository;
import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.exchange.ExchangeRateService;
import com.wonday.wonbankapi.notification.service.BankNotificationCreationService;
import com.wonday.wonbankapi.outbox.service.TransactionOutboxService;
import com.wonday.wonbankapi.outbox.repository.OutboxEventRepository;
import com.wonday.wonbankapi.transaction.repository.*;
import com.wonday.wonbankapi.idempotency.entity.IdempotencyRequest.ClientService;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;
import static com.wonday.wonbankapi.fx.FxDtos.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Tag("integration")
class FxIntegrationTest {
	static final TestDatabase MYSQL = TestDatabase.create("wonbank_fx_test");

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry properties) {
		properties.add("spring.datasource.url", MYSQL::getJdbcUrl);
		properties.add("spring.datasource.username", MYSQL::getUsername);
		properties.add("spring.datasource.password", MYSQL::getPassword);

		properties.add("wonbank.account.encryption-key", () -> TestFixtures.key(11));
		properties.add("wonbank.account.hmac-key", () -> TestFixtures.key(12));
		properties.add("wonbank.account.initialize-existing-key", () -> false);
		properties.add("wonbank.account.bank-code", () -> "020");

		properties.add("wonbank.customer-identity.encryption-key", () -> TestFixtures.key(21));
		properties.add("wonbank.customer-identity.hmac-key", () -> TestFixtures.key(22));

		properties.add("wonbank.one-won.code-hmac-key", () -> TestFixtures.key(31));
		properties.add("wonbank.one-won.source-account-ref", () -> "");
		properties.add("wonbank.insurer.operating-account-ref", () -> "");

		properties.add("wonbank.member-link.farm-service-token", () -> "");
		properties.add("wonbank.member-link.insurance-service-token", () -> "");

		// 이후 추가할 전송 작업자는 이 테스트에서 실행하지 않는다.
		properties.add("wonbank.outbox.enabled", () -> false);
	}
    @Autowired FxService fx;
    @Autowired BankCustomerRepository customers;
    @Autowired BankAccountRepository accounts;
    @Autowired BankTransactionRepository transactions;
    @Autowired BankEntryRepository entries;
    @Autowired OutboxEventRepository events;
    @Autowired BankNotificationCreationService notifications;
    @Autowired FxQuoteRepository quotes;
    @Autowired AccountNumberCrypto crypto;
    @Autowired ObjectMapper json;
    @Autowired MockMvc mvc;
    @Autowired PlatformTransactionManager txManager;
    @Autowired MutableClock clock;
    @MockitoBean ExchangeRateService rates;
    @MockitoSpyBean TransactionOutboxService outbox;
    BankCustomer owner, recipient, domestic;
    BankAccount krw, usd, target;
    String targetNumber;

    @TestConfiguration static class Config {
        @Bean @Primary MutableClock fxClock() { return new MutableClock(); }
    }
    static class MutableClock extends Clock {
        final AtomicReference<Instant> current = new AtomicReference<>(Instant.parse("2026-12-09T00:00:00Z"));
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(instant(), zone); }
        public Instant instant() { return current.get(); }
    }
    @BeforeEach void setup() {
        clock.current.set(Instant.parse("2026-12-09T00:00:00Z"));
        when(rates.latest()).thenReturn(new ExchangeRateService.Rates("KRW", "Frankfurter", List.of(
            new ExchangeRateService.Rate("USD", new BigDecimal("1300.00000000"), LocalDate.of(2026,12,8)))));
        owner = customer(BankCustomer.NationalityType.FOREIGN); recipient = customer(BankCustomer.NationalityType.FOREIGN); domestic = customer(BankCustomer.NationalityType.DOMESTIC);
        krw = account(owner, "1002" + String.format("%09d", owner.getId()), false, 130000);
        usd = open(owner); target = open(recipient);
        targetNumber = fx.accountNumber(recipient.getId(), target.getAccountRef()).get("accountNumber");
    }
    BankCustomer customer(BankCustomer.NationalityType nationality) { return customers.saveAndFlush(new BankCustomer("fx-"+ UUID.randomUUID(), "test-password-hash", "FX Customer", "01000000000", nationality, LocalDateTime.of(2026,12,1,0,0))); }
    BankAccount account(BankCustomer customer, String number, boolean dollar, long balance) {
        BankAccount a = dollar ? BankAccount.openUsdAccount(customer, "020", crypto.encrypt("020", number), crypto.fingerprint("020", number), number.substring(9), LocalDateTime.of(2026,12,1,0,0)) : BankAccount.openCustomerAccount(customer.getId(), "020", crypto.encrypt("020", number), crypto.fingerprint("020", number), number.substring(9), LocalDateTime.of(2026,12,1,0,0));
        if (balance > 0) a.credit(balance); return accounts.saveAndFlush(a);
    }
    BankAccount open(BankCustomer customer) {
        var response = json.readTree(fx.open(customer.getId(), new OpenRequest(UUID.randomUUID().toString())).responsePayload());
        return accounts.findByAccountRefAndCustomerId(response.get("accountRef").asString(), customer.getId()).orElseThrow();
    }
    QuoteResponse quote(String amount) { return fx.quote(owner.getId(), new QuoteRequest(krw.getAccountRef(), usd.getAccountRef(), amount)); }
    void fundUsd() { fx.exchange(owner.getId(), new ExchangeRequest(UUID.randomUUID().toString(), quote("130000").quoteRef())); }
    long balance(BankAccount account) { return accounts.findById(account.getId()).orElseThrow().getBalance(); }

    @Test void oneUsdAccountPerForeignCustomerAndNoPlaintextNumberInReplay() throws Exception {
        String key = UUID.randomUUID().toString();
        String first = fx.open(owner.getId(), new OpenRequest(key)).responsePayload();
        assertThat(json.readTree(fx.open(owner.getId(), new OpenRequest(key)).responsePayload())).isEqualTo(json.readTree(first));
        assertThat(json.readTree(first).get("accountRef").asString()).isEqualTo(usd.getAccountRef());
        assertThat(first).doesNotContain(fx.accountNumber(owner.getId(), usd.getAccountRef()).get("accountNumber"));
        assertThat(accounts.findAllByCustomerIdOrderByIdDesc(owner.getId()).stream().filter(a -> a.getCurrency().equals("USD"))).hasSize(1);
        assertThatThrownBy(() -> fx.open(domestic.getId(), new OpenRequest(UUID.randomUUID().toString()))).isInstanceOf(FxException.class);
        mvc.perform(post("/api/fx/accounts").with(user(new CustomerPrincipal(owner))).contentType(MediaType.APPLICATION_JSON).content("{\"requestRef\":\""+ UUID.randomUUID()+"\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/fx/accounts/"+usd.getAccountRef()+"/number")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/fx/accounts/"+usd.getAccountRef()+"/number").with(user(new CustomerPrincipal(recipient)))).andExpect(status().isNotFound());
    }
    @Test void exchangeIsAtomicHasTwoDenominatedEntriesAndReplaysAfterQuoteExpiry() {
        QuoteResponse quote = quote("13000");
        assertThat(quote.creditAmount()).isEqualTo("10.00");
        String ref = UUID.randomUUID().toString();
        ExchangeRequest request = new ExchangeRequest(ref, quote.quoteRef());
        String result = fx.exchange(owner.getId(), request).responsePayload();
        assertThat(balance(krw)).isEqualTo(117000); assertThat(balance(usd)).isEqualTo(1000);
        var tx = transactions.findByClientServiceAndTransactionTypeAndBusinessReference(ClientService.WONBANK, TransactionType.FX_EXCHANGE, "fx:exchange:"+ref).orElseThrow();
        var ledger = entries.findByTransactionIdOrderByEntryNoAsc(tx.getId());
        assertThat(ledger).extracting(e -> e.getCurrency()+":"+e.getAmountSigned()).containsExactly("KRW:-13000", "USD:1000");
        var event = events.findByTransactionIdAndEventType(tx.getId(), "TRANSACTION_SUCCEEDED").orElseThrow();
        assertThat(notifications.createForEvent(event.getId())).isEqualTo(2);
        assertThat(notifications.createForEvent(event.getId())).isZero();
        clock.current.set(clock.instant().plusSeconds(180));
        assertThat(json.readTree(fx.exchange(owner.getId(), request).responsePayload())).isEqualTo(json.readTree(result));
        assertThat(json.readTree(fx.lookup(owner.getId(), "EXCHANGE", ref).responsePayload())).isEqualTo(json.readTree(result));
        assertThat(balance(usd)).isEqualTo(1000);
        assertThatThrownBy(() -> fx.lookup(recipient.getId(), "EXCHANGE", ref)).isInstanceOf(FxException.class);
        assertThatThrownBy(() -> fx.exchange(owner.getId(), new ExchangeRequest(UUID.randomUUID().toString(), quote.quoteRef()))).isInstanceOf(FxException.class);
    }
    @Test void usdTransferPreservesCentsAndCannotUseKrwRecipient() {
        fundUsd();
        String ref = UUID.randomUUID().toString();
        TransferRequest request = new TransferRequest(ref, usd.getAccountRef(), targetNumber, "12.34");
        String result = fx.transfer(owner.getId(), request).responsePayload();
        assertThat(json.readTree(result).get("debitAmount").asString()).isEqualTo("12.34");
        assertThat(balance(usd)).isEqualTo(8766); assertThat(balance(target)).isEqualTo(1234);
        assertThat(json.readTree(fx.transfer(owner.getId(), request).responsePayload())).isEqualTo(json.readTree(result));
        assertThat(balance(target)).isEqualTo(1234);
        assertThatThrownBy(() -> fx.transfer(owner.getId(), new TransferRequest(ref, usd.getAccountRef(), targetNumber, "12.35"))).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThatThrownBy(() -> fx.transfer(owner.getId(), new TransferRequest(UUID.randomUUID().toString(), usd.getAccountRef(), "1002"+String.format("%09d", owner.getId()), "1.00"))).isInstanceOf(FxException.class);
    }
    @Test void expiredOrCrossOwnerQuoteCannotDebitAndChangedBalanceIsRechecked() {
        QuoteResponse quote = quote("13000");
        assertThatThrownBy(() -> fx.exchange(recipient.getId(), new ExchangeRequest(UUID.randomUUID().toString(), quote.quoteRef()))).isInstanceOf(FxException.class);
        clock.current.set(clock.instant().plusSeconds(120));
        assertThatThrownBy(() -> fx.exchange(owner.getId(), new ExchangeRequest(UUID.randomUUID().toString(), quote.quoteRef()))).isInstanceOf(FxException.class);
        assertThat(balance(krw)).isEqualTo(130000); assertThat(balance(usd)).isZero();
        clock.current.set(Instant.parse("2026-12-09T00:00:00Z"));
        QuoteResponse other = quote("13000");
        new TransactionTemplate(txManager).executeWithoutResult(status -> accounts.findForBalanceChangeById(krw.getId()).orElseThrow().debit(130000));
        assertThatThrownBy(() -> fx.exchange(owner.getId(), new ExchangeRequest(UUID.randomUUID().toString(), other.quoteRef()))).isInstanceOf(FxException.class);
        assertThat(balance(usd)).isZero();
        assertThat(quotes.findById(other.quoteRef()).orElseThrow().getUsedAt()).isNull();
    }
    @Test void outboxFailureRollsBackBothBalancesEntriesAndConsumedQuote() {
        QuoteResponse quote = quote("13000");
        TransactionOutboxService outboxTarget = org.springframework.test.util.AopTestUtils.getUltimateTargetObject(outbox);
        doThrow(new IllegalStateException("outbox failure")).when(outboxTarget).recordSucceeded(any());
        try {
            assertThatThrownBy(() -> fx.exchange(owner.getId(), new ExchangeRequest(UUID.randomUUID().toString(), quote.quoteRef()))).isInstanceOf(IllegalStateException.class);
            assertThat(balance(krw)).isEqualTo(130000); assertThat(balance(usd)).isZero();
            assertThat(quotes.findById(quote.quoteRef()).orElseThrow().getUsedAt()).isNull();
        } finally { doCallRealMethod().when(outboxTarget).recordSucceeded(any()); }
    }
    @Test void concurrentQuoteConsumptionAndUsdTransfersDoNotDoubleSpend() throws Exception {
        fundUsd();
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            CountDownLatch go = new CountDownLatch(1);
            var tasks = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 2; i++) tasks.add(executor.submit(() -> { go.await(); try { fx.transfer(owner.getId(), new TransferRequest(UUID.randomUUID().toString(), usd.getAccountRef(), targetNumber, "75.00")); return true; } catch (FxException e) { return false; } }));
            go.countDown(); int successes = 0; for (var task : tasks) if (task.get(20, TimeUnit.SECONDS)) successes++;
            assertThat(successes).isEqualTo(1); assertThat(balance(usd)).isEqualTo(2500); assertThat(balance(target)).isEqualTo(7500);
        }
    }
    @Test void twoRequestsCannotConsumeTheSameQuoteTwice() throws Exception {
        QuoteResponse q = quote("13000");
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            CountDownLatch go = new CountDownLatch(1);
            var tasks = new ArrayList<Future<Boolean>>();
            for (int i = 0; i < 2; i++) tasks.add(executor.submit(() -> { go.await(); try {
                fx.exchange(owner.getId(), new ExchangeRequest(UUID.randomUUID().toString(), q.quoteRef())); return true;
            } catch (FxException e) { return false; } }));
            go.countDown(); int successes = 0; for (var task : tasks) if (task.get(20, TimeUnit.SECONDS)) successes++;
            assertThat(successes).isEqualTo(1); assertThat(balance(usd)).isEqualTo(1000); assertThat(balance(krw)).isEqualTo(117000);
        }
    }

    @Test void authenticatedHttpApiSupportsQuoteExchangeAndUsdTransferWithCsrf() throws Exception {
        var principal = user(new CustomerPrincipal(owner));
        String quoteBody = mvc.perform(post("/api/fx/quotes").with(principal).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new QuoteRequest(krw.getAccountRef(), usd.getAccountRef(), "13000"))))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(jsonPath("$.creditAmount").value("10.00")).andReturn().getResponse().getContentAsString();
        String q = json.readTree(quoteBody).get("quoteRef").asString();
        String ref = UUID.randomUUID().toString();
        mvc.perform(post("/api/fx/exchanges").with(principal).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new ExchangeRequest(ref,q))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.quoteRef").value(q));
        mvc.perform(get("/api/fx/operations/"+ref).param("kind","EXCHANGE").with(principal))
            .andExpect(status().isOk()).andExpect(jsonPath("$.creditAmount").value("10.00"));
        mvc.perform(post("/api/fx/transfers").with(principal).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new TransferRequest(UUID.randomUUID().toString(),usd.getAccountRef(),targetNumber,"0.01"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.debitAmount").value("0.01"));
        assertThat(balance(usd)).isEqualTo(999); assertThat(balance(target)).isEqualTo(1);
        when(rates.latest()).thenThrow(new ExchangeRateService.Unavailable());
        mvc.perform(post("/api/fx/quotes").with(principal).with(csrf()).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(new QuoteRequest(krw.getAccountRef(),usd.getAccountRef(),"13000"))))
            .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("EXCHANGE_RATES_UNAVAILABLE"));
    }

}
