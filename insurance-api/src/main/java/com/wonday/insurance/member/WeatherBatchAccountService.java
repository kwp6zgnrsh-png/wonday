package com.wonday.insurance.member;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WeatherBatchAccountService {
	static final String LOGIN = "__weather_collection_batch__", PASSWORD = "!WEATHER_BATCH_ONLY!";
	private final JdbcTemplate jdbc;
	@Transactional
	public long memberId() {
		// 공개 로그인·시연 계정과 분리된 작업 이력 주체다. 기존 계정과 충돌해도 승격·덮어쓰기하지 않는다.
		jdbc.update("""
			insert into member (login_id,password_hash,name,role,nationality_type)
			values (?,?,'기상 수집 배치','ADMIN','DOMESTIC') on duplicate key update login_id=login_id
			""", LOGIN, PASSWORD);
		var account = jdbc.queryForMap("select id,role,password_hash from member where login_id=?", LOGIN);
		if (!"ADMIN".equals(account.get("role")) || !PASSWORD.equals(account.get("password_hash"))) throw new IllegalStateException("Weather batch actor is unavailable");
		return ((Number) account.get("id")).longValue();
	}
	@Transactional(readOnly = true)
	public Long existingId() {
		return jdbc.query("select id from member where login_id=? and password_hash=?", (row, index) -> row.getLong(1), LOGIN, PASSWORD).stream().findFirst().orElse(null);
	}
}
