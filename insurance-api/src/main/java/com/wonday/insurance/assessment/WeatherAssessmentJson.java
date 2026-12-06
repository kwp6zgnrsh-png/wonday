package com.wonday.insurance.assessment;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@Component
@RequiredArgsConstructor
public class WeatherAssessmentJson {

	private final ObjectMapper objectMapper;

	public String encode(Object value) {
		try {
			return objectMapper.writeValueAsString(value);
		} catch (JacksonException exception) {
			throw new IllegalStateException("계산 요청을 JSON으로 변환하지 못했습니다.", exception);
		}
	}

	String fingerprint(String payload) {
		try {
			JsonNode tree = objectMapper.reader()
				.with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
				.readTree(payload);

			if (tree == null) {
				throw new IllegalArgumentException("JSON이 필요합니다.");
			}

			String canonical = objectMapper.writeValueAsString(canonicalValue(tree));

			MessageDigest digest = MessageDigest.getInstance("SHA-256");

			return HexFormat.of().formatHex(digest.digest(canonical.getBytes(StandardCharsets.UTF_8)));
		} catch (JacksonException exception) {
			throw new IllegalStateException("JSON 지문을 계산하지 못했습니다.", exception);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 알고리즘을 사용할 수 없습니다.", exception);
		}
	}

	private @Nullable Object canonicalValue(JsonNode node) {
		if (node.isNull()) {
			return null;
		}

		if (node.isObject()) {
			Map<String, Object> values = new TreeMap<>();

			for (Map.Entry<String, JsonNode> entry : node.properties()) {
				values.put(entry.getKey(), canonicalValue(entry.getValue()));
			}

			return values;
		}

		if (node.isArray()) {
			List<Object> values = new ArrayList<>();

			for (JsonNode item : node) {
				values.add(canonicalValue(item));
			}

			return values;
		}

		if (node.isString()) {
			return node.asString();
		}

		if (node.isBoolean()) {
			return node.booleanValue();
		}

		if (node.isNumber()) {
			return node.decimalValue().stripTrailingZeros();
		}

		throw new IllegalArgumentException("지원하지 않는 JSON 값입니다.");
	}
}