package com.wonday.wonbankapi.exchange;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ExchangeRateServiceTest {
    private static final String URL = "https://rates.example/v2/rates?base=KRW&quotes=USD,IDR,PHP";
    private static final String BODY = """
        [{"date":"2026-12-09","base":"KRW","quote":"IDR","rate":10},
         {"date":"2026-12-08","base":"KRW","quote":"USD","rate":0.001},
         {"date":"2026-12-09","base":"KRW","quote":"PHP","rate":0.05}]
        """;
    private MockRestServiceServer upstream;
    private ExchangeRateService service;
    private Clock clock;

    @BeforeEach void setup() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://rates.example");
        upstream = MockRestServiceServer.bindTo(builder).build();
        clock = mock(Clock.class);
        when(clock.instant()).thenReturn(Instant.parse("2026-12-09T00:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        service = new ExchangeRateService(builder.build(), clock);
    }
    @Test void convertsToKrwPerUnitAndCachesTheValidatedCompleteSet() {
        upstream.expect(requestTo(URL)).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));
        var result = service.latest();
        assertThat(result.rates()).extracting(ExchangeRateService.Rate::currency).containsExactly("USD", "IDR", "PHP");
        assertThat(result.rates().getFirst().krwPerUnit()).isEqualByComparingTo(new BigDecimal("1000"));
        assertThat(result.rates().get(1).krwPerUnit()).isEqualByComparingTo(new BigDecimal("0.1"));
        assertThat(service.latest()).isSameAs(result);
        upstream.verify();
    }
    @Test void incompleteOrDuplicateRatesAreNotCached() {
        upstream.expect(requestTo(URL)).andRespond(withSuccess(BODY.replace("\"PHP\"", "\"USD\""), MediaType.APPLICATION_JSON));
        upstream.expect(requestTo(URL)).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));
        assertThatThrownBy(service::latest).isInstanceOf(ExchangeRateService.Unavailable.class);
        assertThat(service.latest().rates()).hasSize(3);
        upstream.verify();
    }
    @Test void zeroNegativeFutureAndStaleValuesAreRejected() {
        for (String invalid : new String[] {BODY.replace("0.001", "0"), BODY.replace("0.001", "-1"),
                BODY.replace("2026-12-08", "2026-12-10"), BODY.replace("2026-12-08", "2026-11-01")}) {
            setup();
            upstream.expect(requestTo(URL)).andRespond(withSuccess(invalid, MediaType.APPLICATION_JSON));
            assertThatThrownBy(service::latest).isInstanceOf(ExchangeRateService.Unavailable.class);
            upstream.verify();
        }
    }
    @Test void expiredCacheDoesNotHideUpstreamFailure() {
        upstream.expect(requestTo(URL)).andRespond(withSuccess(BODY, MediaType.APPLICATION_JSON));
        upstream.expect(requestTo(URL)).andRespond(withServerError());
        service.latest();
        when(clock.instant()).thenReturn(Instant.parse("2026-12-09T00:16:00Z"));
        assertThatThrownBy(service::latest).isInstanceOf(ExchangeRateService.Unavailable.class);
        upstream.verify();
    }
    @Test void apiReturns503WithoutInventingValues() throws Exception {
        upstream.expect(requestTo(URL)).andRespond(withServerError());
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ExchangeRateApi(service)).build();
        mvc.perform(get("/api/exchange-rates")).andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.code").value("EXCHANGE_RATES_UNAVAILABLE"));
        upstream.verify();
    }
}
