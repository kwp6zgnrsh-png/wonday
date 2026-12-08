package com.wonday.insurance.weather;

import static org.assertj.core.api.Assertions.*;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class WeatherObservationParserTests {
	static final String CODE = "477802A001";
	static final LocalDate DATE = LocalDate.of(2026,11,27);
	final WeatherObservationParser parser = new WeatherObservationParser();
	@Test void mapsAverageWindAndRawCumulativeRainWithoutDailyResetOrDifferencing() {
		var rows = parse(item("08:00", "<temp>30.1</temp><hum>80</hum><wn>2.4</wn><wx>99</wx><rn>12.5</rn><other>kept-in-original</other>"),
			item("08:10", "<rn>12.5</rn><wn>2.6</wn><temp>30</temp><hum>81</hum>"));
		assertThat(rows.getFirst().observedAt().toString()).isEqualTo("2026-11-26T23:00");
		assertThat(rows.getFirst().wind()).isEqualByComparingTo("2.4");
		assertThat(rows).allSatisfy(row -> assertThat(row.rainfall()).isEqualByComparingTo("12.5"));
		assertThat(rows.getFirst().qualityStatus()).isEqualTo("OBSERVED");
	}
	@Test void normalizationReadsProviderWindFieldAndPrefersItOverLegacyWn() {
		var rows = parse(item("08:00", "<temp>3.1</temp><hum>70</hum><wind>4.2</wind><rn>0</rn>"),
			item("08:10", "<temp>3.0</temp><hum>71</hum><wind>5.5</wind><wn>99</wn><rn>0</rn>"));
		assertThat(rows.get(0).wind()).isEqualByComparingTo("4.2");
		assertThat(rows.get(1).wind()).isEqualByComparingTo("5.5");
		assertThat(rows).allSatisfy(row -> assertThat(row.quality()).containsEntry("wn", "OBSERVED"));
		assertThat(rows.get(0).qualityStatus()).isEqualTo("OBSERVED");
	}
	@Test void missingBlankAndDashBecomeNullButZeroRemainsAnObservation() {
		var row = parse(item("08:00", "<temp>-</temp><hum> </hum><rn>0</rn>")).getFirst();
		assertThat(row.temperature()).isNull(); assertThat(row.humidity()).isNull(); assertThat(row.wind()).isNull();
		assertThat(row.rainfall()).isEqualByComparingTo("0");
		assertThat(row.quality()).containsEntry("temp","MISSING").containsEntry("hum","MISSING").containsEntry("wn","MISSING").containsEntry("rn","OBSERVED");
		assertThat(row.qualityStatus()).isEqualTo("INCOMPLETE");
	}
	@Test void invalidNumbersAndPrecisionAreNullAndMarkedSeparately() {
		for(String values : List.of("<temp>oops</temp><hum>101</hum><wn>-1</wn><rn>-0.1</rn>",
			"<temp>10000</temp><hum>-1</hum><wn>1.001</wn><rn>1000000</rn>")) {
			var row = parse(item("08:00",values)).getFirst();
			assertThat(row.temperature()).isNull();assertThat(row.humidity()).isNull();assertThat(row.wind()).isNull();assertThat(row.rainfall()).isNull();
			assertThat(row.quality().values()).containsOnly("INVALID");
		}
	}
	@Test void negativeTemperatureAndTrailingZeroPrecisionRemainValid() {
		assertThat(parse(item("08:00","<temp>-10.100</temp>")).getFirst().temperature()).isEqualByComparingTo("-10.1");
	}
	@Test void midnightLabelUsesNextDayUtcAndRetainsSourceLabel() {
		var row=parse(item("24:00:00","<rn>23</rn>")).getFirst();
		assertThat(row.observedAt().toString()).isEqualTo("2026-11-27T15:00");
		assertThat(row.sourceObservedAt()).isEqualTo("2026-11-27 24:00:00");assertThat(row.rainfall()).isEqualByComparingTo("23");
	}
	@Test void rejectsDuplicateNormalizedTimesWrongStationDateAndOffGrid() {
		for(List<String> items : List.of(List.of(item("08:00",""),item("08:00:00","")), List.of(item("08:01","")),
			List.of(item("08:00","").replace(CODE,"OTHER")),List.of(item("08:00","").replace("2026-11-27","2026-11-26")),
			List.of(item("08:00","<wn>1</wn><wn>2</wn>"))))
			assertThatThrownBy(() -> parser.parse(CODE,DATE,items.size(),List.of(page(items.toArray(String[]::new))))).isInstanceOf(WeatherObservationParser.InvalidSource.class);
	}
	@Test void rejectsMalformedXmlExternalEntitiesAndCountMismatch() {
		for(String xml:List.of("<bad", "<!DOCTYPE x [<!ENTITY secret SYSTEM 'file:///hidden'>]><response>&secret;</response>",page(item("08:00",""))))
			assertThatThrownBy(() -> parser.parse(CODE,DATE,2,List.of(xml))).isInstanceOf(WeatherObservationParser.InvalidSource.class);
	}
	@Test void acceptsEmptyResponseAndDoesNotInventMissingTimepoints() {
		assertThat(parser.parse(CODE,DATE,0,List.of("<response><header><result_Code>301</result_Code></header></response>"))).isEmpty();
		assertThat(parse(item("08:00",""),item("08:20",""))).hasSize(2);
	}
	private List<WeatherObservationParser.Row> parse(String...items) {return parser.parse(CODE,DATE,items.length,List.of(page(items)));}
	static String item(String time,String values) {return "<item><stn_Cd>"+CODE+"</stn_Cd><date>"+DATE+" "+time+"</date>"+values+"</item>";}
	static String page(String...items) {return "<response><header><result_Code>200</result_Code></header><body><total_Count>"+items.length+"</total_Count><page_No>1</page_No><items>"+String.join("",items)+"</items></body></response>";}
}
