package com.wonday.farm.insurance.status;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
@Configuration(proxyBeanMethods = false)
public class InsuranceStatusConfig {
    @Bean("farmInsuranceStatusHttpClient")
    HttpClient insuranceStatusHttpClient() {
        return HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    }
}
