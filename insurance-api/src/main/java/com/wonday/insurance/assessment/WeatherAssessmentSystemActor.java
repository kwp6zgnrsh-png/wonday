package com.wonday.insurance.assessment;

import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Component
@RequiredArgsConstructor
class WeatherAssessmentSystemActor {

	// 로그인할 수 없는 작업 이력 주체다. 비밀번호 해시 자리에 BCrypt가 아닌 값을 둬 로그인 경로를 막는다.
	static final String LOGIN = "__weather_assessment_auto__";
	static final String PASSWORD = "!WEATHER_ASSESSMENT_AUTO_ONLY!";

	private final JdbcTemplate jdbc;

	@Transactional
	public long memberId() {
		// 공개·시연·기상 수집 계정과 분리한다. 같은 로그인 ID가 이미 다른 용도로 있으면 승격·덮어쓰기하지 않는다.
		jdbc.update("""
			insert into member (login_id, password_hash, name, role, nationality_type)
			values (?, ?, '위험지수 자동 계산', 'ADMIN', 'DOMESTIC')
			on duplicate key update login_id = login_id
			""", LOGIN, PASSWORD);

		Map<String, Object> account = jdbc.queryForMap("select id, role, password_hash from member where login_id = ?",
			LOGIN);

		if (!"ADMIN".equals(account.get("role")) || !PASSWORD.equals(account.get("password_hash"))) {
			throw new IllegalStateException("위험지수 자동 계산 주체를 사용할 수 없습니다.");
		}

		return ((Number)account.get("id")).longValue();
	}
}
