package com.wonday.insurance.weather;

import com.wonday.insurance.assessment.WeatherAssessmentRequestException;

import static org.assertj.core.api.Assertions.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Optional;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;


/* kwp6zgnrsh */
@DisplayName("농진청 공식 일강수량 XML 파서 단위 테스트")
class RdaDailyRainfallParserTest {

	private static final String STATION_CODE = "486803A001";

	private static final LocalDate OBSERVATION_DATE = LocalDate.of(2026, 7, 7);

	private final RdaDailyRainfallParser parser = new RdaDailyRainfallParser();

	@ParameterizedTest(name = "원본={0}, 기대값={1}")
	@MethodSource("validRainfallValues")
	@DisplayName("유효한 일강수량을 값 변경 없이 소수점 세 자리로 반환한다")
	void parsesValidRainfall(String value, String expected) {
		Optional<BigDecimal> result = parse(success(item(STATION_CODE, "2026-07-07", rn(value))));

		assertThat(result).contains(new BigDecimal(expected));
	}

	static Stream<Arguments> validRainfallValues() {
		return Stream.of(Arguments.of("0", "0.000"), Arguments.of("0.0", "0.000"), Arguments.of("0.000", "0.000"),
			Arguments.of(" 0 ", "0.000"), Arguments.of("12", "12.000"), Arguments.of("12.3", "12.300"),
			Arguments.of("12.345", "12.345"), Arguments.of("12.3450", "12.345"),
			Arguments.of("999999999.999", "999999999.999"));
	}

	@Test
	@DisplayName("공식 0mm는 자료 없음과 구분한다")
	void distinguishesZeroFromMissing() {
		Optional<BigDecimal> zero = parse(success(item(STATION_CODE, "2026-07-07", rn("0"))));

		Optional<BigDecimal> missing = parse(success(item(STATION_CODE, "2026-07-07", "<rn/>")));

		assertThat(zero).contains(new BigDecimal("0.000"));
		assertThat(missing).isEmpty();
	}

	@ParameterizedTest(name = "강수량 XML={0}")
	@ValueSource(strings = {"", "<rn/>", "<rn></rn>", "<rn>   </rn>", "<rn>-1</rn>", "<rn>-999.9</rn>"})
	@DisplayName("누락되거나 비어 있거나 음수인 강수량은 보완 자료로 사용하지 않는다")
	void treatsMissingRainfallAsUnavailable(String rainfallXml) {
		Optional<BigDecimal> result = parse(success(item(STATION_CODE, "2026-07-07", rainfallXml)));

		assertThat(result).isEmpty();
	}

	@Test
	@DisplayName("자료 없음 코드 301이면 빈 결과를 반환한다")
	void acceptsNoDataResultCode() {
		Optional<BigDecimal> result = parse("""
			<response>
			    <header>
			        <result_Code>301</result_Code>
			        <result_Msg>NO DATA</result_Msg>
			    </header>
			</response>
			""");

		assertThat(result).isEmpty();
	}

	@ParameterizedTest(name = "items XML={0}")
	@ValueSource(strings = {"", "<items/>"})
	@DisplayName("성공 응답의 전체 결과가 0건이면 빈 결과를 반환한다")
	void acceptsZeroRows(String itemsXml) {
		Optional<BigDecimal> result = parse(response("200", body("1", "0", itemsXml)));

		assertThat(result).isEmpty();
	}

	@ParameterizedTest(name = "잘못된 강수량={0}")
	@ValueSource(strings = {"abc", "NaN", "null", "1e2", "+1", "1,000", "1 2", "1.2345", "1000000000", "999999999.9991",
		"000000000000000000000000000000000"})
	@DisplayName("잘못된 숫자 형식이나 저장 범위를 벗어난 강수량은 거절한다")
	void rejectsInvalidRainfall(String value) {
		assertInvalid(success(item(STATION_CODE, "2026-07-07", rn(value))));
	}

	@Test
	@DisplayName("요청과 다른 관측소의 자료는 거절한다")
	void rejectsDifferentStation() {
		assertInvalid(success(item("456871A001", "2026-07-07", rn("0"))));
	}

	@ParameterizedTest(name = "응답 날짜={0}")
	@ValueSource(strings = {"2026-07-06", "2026-07-08", "20260707", "2026-07-07 00:00", "invalid"})
	@DisplayName("요청 날짜와 정확히 일치하지 않는 자료는 거절한다")
	void rejectsDifferentOrMalformedDate(String date) {
		assertInvalid(success(item(STATION_CODE, date, rn("0"))));
	}

	@Test
	@DisplayName("하루 조회에 두 건 이상의 자료가 반환되면 거절한다")
	void rejectsMultipleRows() {
		String rows = item(STATION_CODE, "2026-07-07", rn("0")) + item(STATION_CODE, "2026-07-07", rn("1"));

		assertInvalid(response("200", body("1", "2", "<items>" + rows + "</items>")));
	}

	@ParameterizedTest(name = "응답 본문={0}")
	@MethodSource("inconsistentBodies")
	@DisplayName("페이지 번호나 전체 건수와 실제 항목이 맞지 않으면 거절한다")
	void rejectsInconsistentBody(String bodyXml) {
		assertInvalid(response("200", bodyXml));
	}

	static Stream<String> inconsistentBodies() {
		String row = item(STATION_CODE, "2026-07-07", rn("0"));

		return Stream.of(body("2", "1", "<items>" + row + "</items>"), body("0", "1", "<items>" + row + "</items>"),
			body("1", "1", "<items/>"), body("1", "1", ""), body("1", "0", "<items>" + row + "</items>"),
			body("1", "1", "<items>" + row + row + "</items>"), body("1", "0", "<items/><items/>"),
			body("one", "0", "<items/>"), body("1", "-1", "<items/>"), body("1", "10000000", "<items/>"));
	}

	@ParameterizedTest(name = "중복 또는 누락 필드 XML={0}")
	@MethodSource("invalidItems")
	@DisplayName("필수 식별 필드 누락이나 중복 필드는 거절한다")
	void rejectsMissingOrDuplicateFields(String itemXml) {
		assertInvalid(success(itemXml));
	}

	static Stream<String> invalidItems() {
		return Stream.of("""
				<item>
				    <date>2026-07-07</date>
				    <rn>0</rn>
				</item>
				""", """
				<item>
				    <stn_Cd>486803A001</stn_Cd>
				    <rn>0</rn>
				</item>
				""", """
				<item>
				    <stn_Cd>486803A001</stn_Cd>
				    <stn_Cd>486803A001</stn_Cd>
				    <date>2026-07-07</date>
				    <rn>0</rn>
				</item>
				""", """
				<item>
				    <stn_Cd>486803A001</stn_Cd>
				    <date>2026-07-07</date>
				    <date>2026-07-07</date>
				    <rn>0</rn>
				</item>
				""", item(STATION_CODE, "2026-07-07", "<rn>0</rn><rn>1</rn>"),
			item(STATION_CODE, "2026-07-07", "<rn><value>0</value></rn>"));
	}

	@ParameterizedTest(name = "제공기관 오류 코드={0}")
	@ValueSource(strings = {"500", "600", "999"})
	@DisplayName("제공기관의 일시적인 오류를 자료 없음으로 처리하지 않는다")
	void rejectsTemporaryProviderFailure(String resultCode) {
		assertThatThrownBy(() -> parse(response(resultCode, ""))).isInstanceOf(WeatherAssessmentRequestException.class)
			.hasMessage("농진청 일강수량 API가 일시적인 오류를 반환했습니다.");
	}

	@ParameterizedTest(name = "제공기관 거절 코드={0}")
	@ValueSource(strings = {"101", "201", "204", "404", "UNKNOWN"})
	@DisplayName("인증 실패나 요청 거절을 자료 없음으로 처리하지 않는다")
	void rejectsProviderRejection(String resultCode) {
		assertThatThrownBy(() -> parse(response(resultCode, ""))).isInstanceOf(WeatherAssessmentRequestException.class)
			.hasMessage("농진청 일강수량 API가 요청을 거절했습니다.");
	}

	@ParameterizedTest(name = "잘못된 XML={0}")
	@MethodSource("malformedResponses")
	@DisplayName("잘못된 XML 구조와 필수 응답 필드 누락을 거절한다")
	void rejectsMalformedResponse(String xml) {
		assertInvalid(xml);
	}

	static Stream<String> malformedResponses() {
		return Stream.of("not xml", "<response>", "<unexpected/>", "<response/>", "<response><header/></response>", """
				<response>
				    <header><result_Code>200</result_Code></header>
				</response>
				""", """
				<response>
				    <header>
				        <result_Code>200</result_Code>
				        <result_Code>301</result_Code>
				    </header>
				    <body>
				        <page_No>1</page_No>
				        <total_Count>0</total_Count>
				    </body>
				</response>
				""", response("200", "<body><total_Count>0</total_Count></body>"),
			response("200", "<body><page_No>1</page_No></body>"));
	}

	@Test
	@DisplayName("DOCTYPE과 외부 엔티티가 포함된 XML은 거절한다")
	void rejectsExternalEntity() {
		String xml = """
			<?xml version="1.0" encoding="UTF-8"?>
			<!DOCTYPE response [
			    <!ENTITY external SYSTEM "file:///not-a-real-file">
			]>
			<response>
			    <header>
			        <result_Code>200</result_Code>
			    </header>
			    <body>
			        <page_No>1</page_No>
			        <total_Count>1</total_Count>
			        <items>
			            <item>
			                <stn_Cd>486803A001</stn_Cd>
			                <date>2026-07-07</date>
			                <rn>&external;</rn>
			            </item>
			        </items>
			    </body>
			</response>
			""";

		assertInvalid(xml);
	}

	@Test
	@DisplayName("응답이 null이거나 비어 있거나 크기 제한을 넘으면 거절한다")
	void rejectsInvalidResponseSize() {
		assertThatThrownBy(() -> parser.parse(null, STATION_CODE, OBSERVATION_DATE)).isInstanceOf(
			WeatherAssessmentRequestException.class);

		assertThatThrownBy(() -> parser.parse(new byte[0], STATION_CODE, OBSERVATION_DATE)).isInstanceOf(
			WeatherAssessmentRequestException.class);

		assertThatThrownBy(() -> parser.parse(new byte[2_000_001], STATION_CODE, OBSERVATION_DATE)).isInstanceOf(
			WeatherAssessmentRequestException.class);
	}

	private Optional<BigDecimal> parse(String xml) {
		return parser.parse(xml.getBytes(StandardCharsets.UTF_8), STATION_CODE, OBSERVATION_DATE);
	}

	private void assertInvalid(String xml) {
		assertThatThrownBy(() -> parse(xml)).isInstanceOf(WeatherAssessmentRequestException.class)
			.hasMessage("농진청 일강수량 응답 형식이나 값이 올바르지 않습니다.");
	}

	private static String success(String itemXml) {
		return response("200", body("1", "1", "<items>" + itemXml + "</items>"));
	}

	private static String response(String resultCode, String bodyXml) {
		return """
			<response>
			    <header>
			        <result_Code>%s</result_Code>
			    </header>
			    %s
			</response>
			""".formatted(resultCode, bodyXml);
	}

	private static String body(String pageNumber, String totalCount, String itemsXml) {
		return """
			<body>
			    <page_No>%s</page_No>
			    <total_Count>%s</total_Count>
			    %s
			</body>
			""".formatted(pageNumber, totalCount, itemsXml);
	}

	private static String item(String stationCode, String date, String rainfallXml) {
		return """
			<item>
			    <stn_Cd>%s</stn_Cd>
			    <date>%s</date>
			    %s
			</item>
			""".formatted(stationCode, date, rainfallXml);
	}

	private static String rn(String value) {
		return "<rn>" + value + "</rn>";
	}
}