package com.wonday.insurance.member;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class MemberLoginIdPolicy {
	private final JdbcTemplate jdbc;
	boolean reserved(String loginId) {
		// 대소문자·악센트·폭·패딩 비교를 Java로 추측하지 않고 실제 UNIQUE 컬럼의 비교 규칙을 사용한다.
		var column = jdbc.queryForMap("""
			select CHARACTER_SET_NAME as charset_name, COLLATION_NAME as collation_name
			from information_schema.columns where table_schema=database() and table_name='member' and column_name='login_id'
			""");
		String charset = String.valueOf(column.get("charset_name")), collation = String.valueOf(column.get("collation_name"));
		if (!charset.matches("[A-Za-z0-9_]+") || !collation.matches("[A-Za-z0-9_]+")) throw new IllegalStateException("Login collation is unavailable");
		String cast = "cast(? as char character set " + charset + ") collate " + collation;
		// 배치 전용 주체도 같은 예약 공간을 사용한다. 일반 가입으로 선점할 수 없어야 한다.
		return Boolean.TRUE.equals(jdbc.queryForObject("select ((" + cast + ") = (" + cast + ")) or ((" + cast + ") = (" + cast + ")) or ((" + cast + ") = (" + cast + "))",
			Boolean.class, loginId, "__wonday_demo_admin__", loginId, "__weather_collection_batch__", loginId, PublicAdminAccountService.LOGIN_ID));
	}
}
