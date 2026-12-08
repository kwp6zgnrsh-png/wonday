package com.wonday.insurance.assessment;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Component
@RequiredArgsConstructor
class WeatherAssessmentAutoRequestCandidates {

	private final JdbcTemplate jdbc;

	/**
	 * 자동 계산 요청 후보. 심사 대기 중이고 관측소가 선정됐으며 계산 요청·평가 결과가 한 번도 없는 접수만 고른다.
	 * 기상 자료 준비 여부는 호출부가 관측 원본으로 따로 확인한다.
	 */
	@Transactional(readOnly = true)
	public List<Candidate> find(int limit) {
		if (limit <= 0) {
			throw new IllegalArgumentException("조회 건수는 양수여야 합니다.");
		}

		return jdbc.query("""
			select c.id,
			       ws.station_code,
			       json_unquote(json_extract(c.work_snapshot, '$.agreedWorkDate')),
			       json_unquote(json_extract(e.source_payload, '$.weatherReasonCode'))
			from claim_case c
			join claim_weather_station s on s.claim_case_id = c.id
			join weather_station ws on ws.id = s.station_id and ws.provider = 'RDA'
			join platform_work_event e on e.id = c.trigger_event_id
			where c.status = 'REVIEWING'
			  and not exists (
			      select 1 from ai_analysis_job j
			      where j.claim_case_id = c.id and j.request_id is not null
			  )
			  and not exists (
			      select 1 from risk_assessment r where r.claim_case_id = c.id
			  )
			order by c.id
			limit ?
			""", (row, index) -> new Candidate(row.getLong(1), row.getString(2), text(row.getString(3)),
			text(row.getString(4))), limit);
	}

	// JSON null은 json_unquote 결과가 문자열 "null"이다.
	private static @Nullable String text(@Nullable String value) {
		return value == null || "null".equals(value) || value.isBlank() ? null : value;
	}

	/* kwp6zgnrsh */
	record Candidate(long claimCaseId, String stationCode, @Nullable String workDate, @Nullable String weatherReasonCode) {
	}
}
