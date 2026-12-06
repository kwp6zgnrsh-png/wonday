package com.wonday.insurance.weather;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import com.wonday.insurance.assessment.WeatherAssessmentRequestException;

/* kwp6zgnrsh */
@Component
class RdaDailyRainfallParser {

	private static final int MAX_RESPONSE_BYTES = 2_000_000;

	private static final BigDecimal MAX_RAINFALL = new BigDecimal("999999999.999");

	Optional<BigDecimal> parse(byte[] response, String stationCode, LocalDate observationDate) {
		Objects.requireNonNull(stationCode, "관측소 코드가 필요합니다.");
		Objects.requireNonNull(observationDate, "관측일이 필요합니다.");

		if (response == null || response.length == 0 || response.length > MAX_RESPONSE_BYTES) {
			throw invalid();
		}

		Element root = parseXml(response);

		if (!"response".equals(root.getTagName())) {
			throw invalid();
		}

		Element header = one(root, "header");
		String resultCode = text(header, "result_Code");

		if ("301".equals(resultCode)) {
			return Optional.empty();
		}

		if (List.of("500", "600", "999").contains(resultCode)) {
			throw new WeatherAssessmentRequestException(HttpStatus.SERVICE_UNAVAILABLE,
				"DAILY_RAINFALL_API_UNAVAILABLE", "농진청 일강수량 API가 일시적인 오류를 반환했습니다.");
		}

		if (!"200".equals(resultCode)) {
			throw new WeatherAssessmentRequestException(HttpStatus.BAD_GATEWAY, "DAILY_RAINFALL_PROVIDER_REJECTED",
				"농진청 일강수량 API가 요청을 거절했습니다.");
		}

		Element body = one(root, "body");

		int pageNumber = integer(body, "page_No");
		int totalCount = integer(body, "total_Count");

		if (pageNumber != 1 || totalCount > 1) {
			throw invalid();
		}

		List<Element> itemsContainers = children(body, "items");

		if (itemsContainers.size() > 1) {
			throw invalid();
		}

		List<Element> items = itemsContainers.isEmpty() ? List.of() : children(itemsContainers.getFirst(), "item");

		if (items.size() != totalCount) {
			throw invalid();
		}

		if (totalCount == 0) {
			return Optional.empty();
		}

		Element item = items.getFirst();

		if (!stationCode.equals(text(item, "stn_Cd")) || !observationDate.toString().equals(text(item, "date"))) {
			throw invalid();
		}

		return rainfall(item);
	}

	private Optional<BigDecimal> rainfall(Element item) {
		List<Element> values = children(item, "rn");

		if (values.isEmpty()) {
			return Optional.empty();
		}

		if (values.size() != 1) {
			throw invalid();
		}

		String value = scalar(values.getFirst());

		if (value.isEmpty()) {
			return Optional.empty();
		}

		// 지수 표기나 임의 문자열은 강수량으로 해석하지 않는다.
		if (value.length() > 32 || !value.matches("-?[0-9]+(?:\\.[0-9]+)?")) {
			throw invalid();
		}

		BigDecimal rainfall = new BigDecimal(value);

		// 음수 결측 표시는 0mm로 바꾸지 않는다.
		if (rainfall.signum() < 0) {
			return Optional.empty();
		}

		if (rainfall.compareTo(MAX_RAINFALL) > 0) {
			throw invalid();
		}

		try {
			return Optional.of(rainfall.setScale(3, RoundingMode.UNNECESSARY));
		} catch (ArithmeticException exception) {
			throw invalid();
		}
	}

	private Element parseXml(byte[] response) {
		try {
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();

			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
			factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);

			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
			factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
			factory.setXIncludeAware(false);
			factory.setExpandEntityReferences(false);

			DocumentBuilder builder = factory.newDocumentBuilder();
			builder.setErrorHandler(new DefaultHandler());

			return builder.parse(new ByteArrayInputStream(response)).getDocumentElement();
		} catch (ParserConfigurationException | SAXException | IOException exception) {
			throw invalid();
		}
	}

	private int integer(Element parent, String name) {
		String value = text(parent, name);

		if (!value.matches("[0-9]{1,7}")) {
			throw invalid();
		}

		return Integer.parseInt(value);
	}

	private String text(Element parent, String name) {
		return scalar(one(parent, name));
	}

	private String scalar(Element element) {
		for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (child instanceof Element) {
				throw invalid();
			}
		}

		return element.getTextContent().strip();
	}

	private Element one(Element parent, String name) {
		List<Element> elements = children(parent, name);

		if (elements.size() != 1) {
			throw invalid();
		}

		return elements.getFirst();
	}

	private List<Element> children(Element parent, String name) {
		List<Element> elements = new ArrayList<>();

		for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
			if (child instanceof Element element && name.equals(element.getTagName())) {
				elements.add(element);
			}
		}

		return elements;
	}

	private WeatherAssessmentRequestException invalid() {
		return new WeatherAssessmentRequestException(HttpStatus.BAD_GATEWAY, "INVALID_DAILY_RAINFALL_RESPONSE",
			"농진청 일강수량 응답 형식이나 값이 올바르지 않습니다.");
	}
}