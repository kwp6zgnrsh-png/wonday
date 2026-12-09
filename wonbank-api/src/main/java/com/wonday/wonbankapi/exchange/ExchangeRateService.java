package com.wonday.wonbankapi.exchange;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class ExchangeRateService {
    private static final List<String> CURRENCIES = List.of("USD", "IDR", "PHP");
    private final RestClient client;
    private final Clock clock;
    private Rates cached;
    private Instant expiresAt = Instant.MIN;

    @Autowired
    public ExchangeRateService(Clock clock) {
        this(createClient(), clock);
    }

    ExchangeRateService(RestClient client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    private static RestClient createClient() {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().baseUrl("https://api.frankfurter.dev")
            .requestFactory(factory).build();
    }

    // One bounded request per cache period, shared by all logged-in viewers.
    public synchronized Rates latest() {
        if (cached != null && clock.instant().isBefore(expiresAt)) return cached;
        try {
            ProviderRate[] response = client.get().uri("/v2/rates?base=KRW&quotes=USD,IDR,PHP")
                .retrieve().body(ProviderRate[].class);
            if (response == null || response.length != CURRENCIES.size()) throw new IllegalArgumentException();
            Map<String, ProviderRate> byCurrency = Arrays.stream(response)
                .collect(Collectors.toMap(ProviderRate::quote, Function.identity()));
            LocalDate today = LocalDate.now(clock);
            List<Rate> rates = CURRENCIES.stream().map(currency -> {
                ProviderRate row = byCurrency.get(currency);
                if (row == null || !"KRW".equals(row.base()) || row.rate() == null || row.rate().signum() <= 0
                    || row.date() == null || row.date().isAfter(today) || row.date().isBefore(today.minusDays(10))) {
                    throw new IllegalArgumentException();
                }
                return new Rate(currency, BigDecimal.ONE.divide(row.rate(), 8, RoundingMode.HALF_UP), row.date());
            }).toList();
            cached = new Rates("KRW", "Frankfurter", rates);
            expiresAt = clock.instant().plus(Duration.ofMinutes(15));
            return cached;
        } catch (RuntimeException failure) {
            // Do not present stale or placeholder values as current exchange rates.
            throw new Unavailable();
        }
    }

    record ProviderRate(LocalDate date, String base, String quote, BigDecimal rate) { }
    public record Rate(String currency, BigDecimal krwPerUnit, LocalDate asOf) { }
    public record Rates(String baseCurrency, String source, List<Rate> rates) { }
    public static final class Unavailable extends RuntimeException { }
}
