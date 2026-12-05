package com.wonday.insurance.assessment;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/* kwp6zgnrsh */
final class WeatherAssessmentRecoveryFixtures {

	static final String PASSWORD = "iadmin123";

	private static final String PASSWORD_HASH = "$2a$10$s16T37Lewkav3vXLW.L30u4XJZw3ZxdhwvsjGUt3p7TcA8MBV4xBG";

	private final JdbcTemplate jdbc;
	private final ObjectMapper objectMapper;

	WeatherAssessmentRecoveryFixtures(JdbcTemplate jdbc, ObjectMapper objectMapper) {
		this.jdbc = jdbc;
		this.objectMapper = objectMapper;
	}

	Fixture create() {
		String suffix = UUID.randomUUID().toString();

		String adminLogin = "recovery-admin-" + suffix;
		String workerLogin = "recovery-worker-" + suffix;

		long adminId = member(adminLogin, "ADMIN");
		long ownerId = member(workerLogin, "WORKER");

		long linkId = insert("""
			insert into platform_link (
			    member_id, platform_worker_id,
			    consent_version, consented_at
			)
			values (?, ?, 'test-v1', '2026-06-01 00:00:00')
			""", ownerId, ownerId);

		long productId = insert("""
			insert into insurance_product (
			    product_code, name, description, status
			)
			values (?, 'Recovery Test', 'Test only', 'ACTIVE')
			""", "recovery-" + suffix);

		long versionId = insert("""
			insert into product_version (
			    product_id, version_no, sales_start_at,
			    terms_text, premium_terms,
			    eligible_work_groups_json, station_selection_rule,
			    window_rule, index_rules_json, payout_rules_json
			)
			values (
			    ?, 1, '2026-06-01 00:00:00',
			    'Test terms', '{}', '[]', '{}', '{}', '{}', '{}'
			)
			""", productId);

		long contractId = insert("""
			insert into insurance_contract (
			    member_id, product_version_id,
			    terms_accepted, accepted_at,
			    coverage_from, coverage_to, status
			)
			values (
			    ?, ?, true, '2026-06-01 00:00:00',
			    '2026-06-01 00:00:00',
			    '2027-06-01 00:00:00', 'ACTIVE'
			)
			""", ownerId, versionId);

		Map<String, Object> station = jdbc.queryForMap("""
			select id, latitude, longitude
			from weather_station
			where provider = 'RDA'
			  and station_code = '486803A001'
			""");

		long stationId = ((Number)station.get("id")).longValue();

		ObjectNode work = objectMapper.createObjectNode();

		work.put("assignmentId", ownerId);
		work.put("workerId", ownerId);
		work.put("confirmedAt", "2026-12-02T09:00:00+09:00");
		work.put("agreedWorkDate", "2026-12-04");
		work.put("agreedTimeZone", "Asia/Seoul");
		work.put("agreedWorkLocation", "Recovery test farm");
		work.put("agreedCropCode", "CABBAGE");
		work.put("agreedWorkTypeCode", "HARVEST");
		work.put("agreedWorkGroupId", "OPEN_FIELD_HARVEST");
		work.put("agreedStartAt", "2026-12-04T08:00:00+09:00");
		work.put("agreedEndAt", "2026-12-04T17:00:00+09:00");
		work.putNull("agreedBreakStartAt");
		work.putNull("agreedBreakEndAt");
		work.put("agreedDailyWage", 142300);

		work.put("agreedLatitude", ((Number)station.get("latitude")).doubleValue());
		work.put("agreedLongitude", ((Number)station.get("longitude")).doubleValue());

		ObjectNode event = objectMapper.createObjectNode();

		event.put("assignmentId", ownerId);
		event.put("changeType", "CANCELLED");
		event.put("reasonCode", "WEATHER");
		event.put("weatherReasonCode", "RAIN");
		event.put("effectiveAt", "2026-12-04T07:00:00+09:00");

		String snapshot = objectMapper.writeValueAsString(work);

		long eventId = insert("""
			insert into platform_work_event (
			    platform_link_id, source_change_id, source_version,
			    platform_assignment_id, event_type, reason_code,
			    occurred_at, source_updated_at, received_at,
			    intake_next_attempt_at, source_payload, work_snapshot
			)
			values (
			    ?, ?, '1', ?, 'CANCELLED', 'WEATHER',
			    '2026-12-03 22:00:00', '2026-12-03 22:00:00',
			    '2026-12-05 00:00:00', '2026-12-05 00:00:00', ?, ?
			)
			""", linkId, ownerId, ownerId, objectMapper.writeValueAsString(event), snapshot);

		long claimId = insert("""
			insert into claim_case (
			    contract_id, platform_assignment_id, trigger_event_id,
			    opened_via, work_snapshot, status,
			    opened_at, updated_at
			)
			values (
			    ?, ?, ?, 'AUTO', ?, 'REVIEWING',
			    '2026-12-05 00:00:00', '2026-12-05 00:00:00'
			)
			""", contractId, ownerId, eventId, snapshot);

		jdbc.update("""
			insert into claim_weather_station (
			    claim_case_id, station_id, distance_meters,
			    selection_rule, selected_at
			)
			values (?, ?, 0, 'test-v1', '2026-12-05 00:00:00')
			""", claimId, stationId);

		return new Fixture(adminId, adminLogin, workerLogin, claimId);
	}

	private long member(String loginId, String role) {
		return insert("""
			insert into member (
			    login_id, password_hash, name,
			    role, nationality_type
			)
			values (?, ?, 'Recovery Test Member', ?, 'DOMESTIC')
			""", loginId, PASSWORD_HASH, role);
	}

	private long insert(String sql, Object... values) {
		GeneratedKeyHolder holder = new GeneratedKeyHolder();

		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);

			for (int index = 0; index < values.length; index++) {
				statement.setObject(index + 1, values[index]);
			}

			return statement;
		}, holder);

		return Objects.requireNonNull(holder.getKey()).longValue();
	}

	/* kwp6zgnrsh */
	record Fixture(long adminId, String adminLogin, String workerLogin, long claimId) {
	}
}