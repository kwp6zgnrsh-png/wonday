package com.wonday.insurance.weather;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

/** 원본 단위·누적값을 유지하는 변환기. 보간·강수 차분·모델 입력 집계는 하지 않는다. */
@Component
class WeatherObservationParser {
	// v2: 제공 기관의 풍속 필드 <wind>를 정규화에도 사용한다. v1은 <wn>만 읽어 <wind>로 오는 풍속이 모두 비어 저장됐다.
	// 버전이 바뀌면 저장된 원본이 새 버전으로 다시 정리되고, v1 행은 기록으로 남는다.
	static final String VERSION = "rda-tenmin-v2";
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);
	List<Row> parse(String station, LocalDate date, int expectedCount, List<String> pages) {
		return parse(station,date,expectedCount,pages,false);
	}
	/** 원본 표시용. 정규화(v2)와 같은 규칙으로 읽는다. */
	List<Row> parseSourceView(String station, LocalDate date, int expectedCount, List<String> pages) {
		return parse(station,date,expectedCount,pages,true);
	}
	private List<Row> parse(String station, LocalDate date, int expectedCount, List<String> pages, boolean sourceView) {
		try { return checked(station, date, expectedCount, pages,sourceView); }
		catch (WeatherException | IllegalArgumentException | java.time.DateTimeException invalid) { throw new InvalidSource(); }
	}
	private List<Row> checked(String station, LocalDate date, int expectedCount, List<String> pages, boolean sourceView) {
		if (pages == null || pages.isEmpty() || pages.size() > 20 || pages.stream().anyMatch(java.util.Objects::isNull) || expectedCount < 0 || expectedCount > 144) throw new InvalidSource();
		List<Row> rows = new ArrayList<>(); var times = new HashSet<LocalDateTime>();
		for (int i = 0; i < pages.size(); i++) {
			var page = RdaXml.page(pages.get(i).getBytes(StandardCharsets.UTF_8), i + 1, 144, true);
			if (page.total() != expectedCount || (expectedCount == 0 && pages.size() != 1)) throw new InvalidSource();
			for (var item : page.items()) {
				if (!RdaXml.text(item, "stn_Cd").equals(station)) throw new InvalidSource();
				String label = RdaXml.text(item, "date"); LocalDateTime utc = timestamp(date, label);
				if (!times.add(utc)) throw new InvalidSource();
				var temp = value(item, "temp", 6, false, null);
				var hum = value(item, "hum", 5, true, new BigDecimal("100"));
				// 풍속은 <wind>를 우선 사용하고, 없을 때만 예전 형식의 <wn>을 읽는다.
				var wind = value(item, !RdaXml.children(item,"wind").isEmpty() ? "wind" : "wn", 6, true, null);
				var rain = value(item, "rn", 8, true, null);
				rows.add(new Row(utc, label, temp.number(), hum.number(), wind.number(), rain.number(),
					Map.of("temp", temp.quality(), "hum", hum.quality(), "wn", wind.quality(), "rn", rain.quality())));
			}
		}
		if (rows.size() != expectedCount) throw new InvalidSource();
		return List.copyOf(rows);
	}
	private static LocalDateTime timestamp(LocalDate date, String label) {
		// 제공 기관의 24:00은 다음 날 00:00이다. rn은 가공하지 않고 원래 날짜·시각도 함께 저장한다.
		if (!label.matches(java.util.regex.Pattern.quote(date.toString()) + " (?:[01][0-9]|2[0-3]):[0-5][0-9](?::00)?|"
			+ java.util.regex.Pattern.quote(date.toString()) + " 24:00(?::00)?")) throw new InvalidSource();
		LocalDateTime local = label.contains(" 24:00") ? date.plusDays(1).atTime(LocalTime.MIDNIGHT)
			: LocalDateTime.parse(label.length() == 16 ? label + ":00" : label, TIME);
		if (local.getMinute() % 10 != 0) throw new InvalidSource();
		return local.atOffset(ZoneOffset.ofHours(9)).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
	}
	private static Value value(Element item, String field, int precision, boolean nonnegative, BigDecimal maximum) {
		var found = RdaXml.children(item, field);
		if (found.size() > 1) throw new InvalidSource();
		String raw = found.isEmpty() ? "" : found.getFirst().getTextContent().strip();
		if (raw.isEmpty() || raw.equals("-")) return new Value(null, "MISSING");
		try {
			if (!raw.matches("[+-]?[0-9]+(?:\\.[0-9]+)?")) return new Value(null, "INVALID");
			BigDecimal number = new BigDecimal(raw).setScale(2, RoundingMode.UNNECESSARY);
			if (number.precision() > precision || nonnegative && number.signum() < 0 || maximum != null && number.compareTo(maximum) > 0)
				return new Value(null, "INVALID");
			return new Value(number, "OBSERVED");
		} catch (ArithmeticException | NumberFormatException invalid) { return new Value(null, "INVALID"); }
	}
	record Row(LocalDateTime observedAt, String sourceObservedAt, BigDecimal temperature, BigDecimal humidity,
		BigDecimal wind, BigDecimal rainfall, Map<String, String> quality) {
		String qualityStatus() { return quality.values().stream().allMatch("OBSERVED"::equals) ? "OBSERVED" : "INCOMPLETE"; }
	}
	private record Value(BigDecimal number, String quality) {}
	static class InvalidSource extends RuntimeException { InvalidSource() { super("Invalid archived weather observations"); } }
}
