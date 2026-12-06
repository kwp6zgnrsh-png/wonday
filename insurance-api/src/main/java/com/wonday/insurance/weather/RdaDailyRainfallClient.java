package com.wonday.insurance.weather;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Objects;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import com.wonday.insurance.assessment.WeatherAssessmentRequestException;

/* kwp6zgnrsh */
@Component
public class RdaDailyRainfallClient {

	private static final String PATH = "/WeatherObsrInfo/V3/GnrlWeather/getWeatherTermDayList3";

	private static final int MAX_RESPONSE_BYTES = 2_000_000;

	private final RestClient http;
	private final String baseUrl;
	private final String serviceKey;

	RdaDailyRainfallClient(@Qualifier("rdaRestClient") RestClient http,
		@Value("${insurance.weather.base-url}") String baseUrl,
		@Value("${insurance.weather.service-key:}") String serviceKey) {
		this.http = http;
		this.baseUrl = baseUrl;
		this.serviceKey = serviceKey;
	}

	@Transactional(propagation = Propagation.NEVER)
	public byte[] fetch(String stationCode, LocalDate observationDate) {
		validateInput(stationCode, observationDate);

		URI uri = buildUri(stationCode, observationDate);

		try {
			return http.get().uri(uri).accept(MediaType.APPLICATION_XML).exchange((request, response) -> {
				int status = response.getStatusCode().value();

				if (status == 429 || status >= 500) {
					throw unavailable();
				}

				if (status != 200) {
					throw new WeatherAssessmentRequestException(HttpStatus.BAD_GATEWAY,
						"DAILY_RAINFALL_PROVIDER_REJECTED", "농진청 일강수량 API가 요청을 거절했습니다.");
				}

				byte[] body = response.getBody().readNBytes(MAX_RESPONSE_BYTES + 1);

				if (body.length == 0 || body.length > MAX_RESPONSE_BYTES) {
					throw new WeatherAssessmentRequestException(HttpStatus.BAD_GATEWAY,
						"INVALID_DAILY_RAINFALL_RESPONSE", "농진청 일강수량 응답 크기가 올바르지 않습니다.");
				}

				return body;
			});
		} catch (RestClientException exception) {
			// 예외에 인증키가 포함된 요청 URL이 노출되지 않도록 한다.
			throw unavailable();
		}
	}

	private URI buildUri(String stationCode, LocalDate observationDate) {
		if (serviceKey == null || serviceKey.isBlank()) {
			throw new WeatherAssessmentRequestException(HttpStatus.SERVICE_UNAVAILABLE, "WEATHER_API_NOT_CONFIGURED",
				"농진청 API 인증키가 설정되지 않았습니다.");
		}

		String decodedKey;

		try {
			// Encoding 키는 한 번 해제하고, 일반 키의 '+'는 그대로 보존한다.
			decodedKey = UriUtils.decode(serviceKey, StandardCharsets.UTF_8);
		} catch (IllegalArgumentException exception) {
			throw new WeatherAssessmentRequestException(HttpStatus.SERVICE_UNAVAILABLE, "WEATHER_API_NOT_CONFIGURED",
				"농진청 API 인증키 형식이 올바르지 않습니다.");
		}

		return UriComponentsBuilder.fromUriString(baseUrl)
			.path(PATH)
			.queryParam("Page_No", 1)
			.queryParam("Page_Size", 20)
			.queryParam("begin_Date", observationDate.toString())
			.queryParam("end_Date", observationDate.toString())
			.queryParam("obsr_Spot_Cd", stationCode)
			.queryParam("serviceKey", "{key}")
			.encode()
			.buildAndExpand(decodedKey)
			.toUri();
	}

	private void validateInput(String stationCode, LocalDate observationDate) {
		if (stationCode == null || !stationCode.matches("[0-9A-Z]{10}")) {
			throw new IllegalArgumentException("유효한 농진청 관측소 코드가 필요합니다.");
		}

		Objects.requireNonNull(observationDate, "일강수량 관측일이 필요합니다.");
	}

	private WeatherAssessmentRequestException unavailable() {
		return new WeatherAssessmentRequestException(HttpStatus.SERVICE_UNAVAILABLE, "DAILY_RAINFALL_API_UNAVAILABLE",
			"농진청 일강수량 API에 일시적으로 접근할 수 없습니다.");
	}
}
