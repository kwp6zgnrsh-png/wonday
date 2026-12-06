package com.wonday.insurance.weather;

import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.wonday.insurance.assessment.WeatherAssessmentJson;
import com.wonday.insurance.assessment.WeatherAssessmentRequestException;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class WeatherDailyRainfallCollector {

	private final RdaDailyRainfallClient client;
	private final RdaDailyRainfallParser parser;
	private final WeatherDailyRainfallStore store;
	private final WeatherAssessmentJson json;

	@Transactional(propagation = Propagation.NEVER)
	public Optional<WeatherDailyRainfall> collect(long stationId, String stationCode, LocalDate observationDate) {
		if (stationId <= 0) {
			throw new IllegalArgumentException("유효한 관측소 ID가 필요합니다.");
		}

		byte[] response = client.fetch(stationCode, observationDate);

		Optional<BigDecimal> rainfall = parser.parse(response, stationCode, observationDate);

		if (rainfall.isEmpty()) {
			// 자료가 없는 경우에는 0mm로 저장하지 않는다.
			return Optional.empty();
		}

		String originalXml = decodeUtf8(response);

		// 응답 원문을 페이지별 문자열 배열로 보관한다.
		String payloadPagesJson = json.encode(List.of(originalXml));

		// 파싱한 값이 아니라 수신한 원본 바이트의 해시를 계산한다.
		String payloadSha256 = sha256(response);

		WeatherDailyRainfall saved = store.save(stationId, stationCode, observationDate, rainfall.get(), payloadSha256,
			payloadPagesJson);

		return Optional.of(saved);
	}

	private String decodeUtf8(byte[] response) {
		try {
			return StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(response))
				.toString();
		} catch (CharacterCodingException exception) {
			throw new WeatherAssessmentRequestException(HttpStatus.BAD_GATEWAY, "INVALID_DAILY_RAINFALL_RESPONSE",
				"농진청 일강수량 응답을 UTF-8로 읽을 수 없습니다.");
		}
	}

	private String sha256(byte[] response) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");

			return HexFormat.of().formatHex(digest.digest(response));
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 알고리즘을 사용할 수 없습니다.", exception);
		}
	}
}