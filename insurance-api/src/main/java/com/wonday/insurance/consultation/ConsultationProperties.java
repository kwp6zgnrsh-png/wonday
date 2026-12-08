package com.wonday.insurance.consultation;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Getter
@Setter
@Validated
@ConfigurationProperties("insurance.consultation-agent")
public class ConsultationProperties {
    private boolean enabled;
    @jakarta.validation.constraints.DecimalMin("0") private java.math.BigDecimal inputUsdPerMillion = java.math.BigDecimal.ZERO;
    @jakarta.validation.constraints.DecimalMin("0") private java.math.BigDecimal outputUsdPerMillion = java.math.BigDecimal.ZERO;
    @NotBlank private String model = "gpt-5.4-mini";
    @Min(2) @Max(6) private int maxModelCalls = 4;
    @Min(1) @Max(12) private int maxToolCalls = 8;
    @Min(1) @Max(30) private int timeoutSeconds = 15;
}
