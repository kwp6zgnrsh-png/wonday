package com.wonday.farm.notification;

import static org.mockito.Mockito.mock;

import java.lang.reflect.Constructor;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.MemberRole;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

// 고용주 알림 단위 테스트 공용 도우미(검증자 작성, 2026-12-04). 모든 값은 가상이다.
// FakeJdbc는 SQL 문자열과 인자를 기록하고 테스트가 정한 행을 돌려줄 뿐이다. 실제 MySQL의 UNIQUE·잠금·coalesce·
// 트랜잭션 롤백은 실행하지 않는다. SQL 문자열 검사는 정적 확인이며 DB 적용 성공을 뜻하지 않는다.
final class NotificationTestSupport {
	static final long EMPLOYER_ID = 2002L;
	static final long OTHER_EMPLOYER_ID = 2003L;
	static final long WORKER_ID = 1001L;

	private NotificationTestSupport() {}

	record Call(String kind, String sql, List<Object> args) {}

	static final class FakeJdbc extends JdbcTemplate {
		final List<Call> calls = new ArrayList<>();
		final List<String> events;
		Function<Call, List<Map<String, Object>>> rows = call -> List.of();
		Function<Call, Object> single = call -> 0L;
		Function<Call, Integer> updates = call -> 1;
		Function<Call, List<Long>> ids = call -> List.of();

		FakeJdbc(List<String> events) { this.events = events; }
		FakeJdbc() { this(new ArrayList<>()); }

		private Call record(String kind, String sql, Object[] args) {
			var call = new Call(kind, sql, args == null ? List.of() : Arrays.asList(args.clone()));
			calls.add(call); events.add(kind);
			return call;
		}

		@Override
		public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
			var call = record("query", sql, args);
			var out = new ArrayList<T>();
			int n = 0;
			for (var row : rows.apply(call)) {
				try { out.add(mapper.mapRow(resultSet(row), n++)); } catch (java.sql.SQLException e) { throw new IllegalStateException(e); }
			}
			return out;
		}

		@Override
		@SuppressWarnings("unchecked")
		public <T> T queryForObject(String sql, Class<T> type, Object... args) { return (T) single.apply(record("queryForObject", sql, args)); }

		@Override
		public int update(String sql, Object... args) { return updates.apply(record("update", sql, args)); }

		@Override
		@SuppressWarnings("unchecked")
		public <T> List<T> queryForList(String sql, Class<T> type, Object... args) { return (List<T>) ids.apply(record("queryForList", sql, args)); }

		List<Call> of(String kind) { return calls.stream().filter(c -> c.kind().equals(kind)).toList(); }
	}

	// 이름·순번으로 값을 돌려주는 가짜 ResultSet. getObject(name, type)·getObject(index, type)·getLong·getString만 지원한다.
	static ResultSet resultSet(Map<String, Object> row) {
		var keys = new ArrayList<>(row.keySet());
		return mock(ResultSet.class, invocation -> {
			Object key = invocation.getArguments().length > 0 ? invocation.getArgument(0) : null;
			Object value = key instanceof Integer i ? row.get(keys.get(i - 1)) : row.get(key);
			return switch (invocation.getMethod().getName()) {
				case "getLong" -> value == null ? 0L : ((Number) value).longValue();
				case "getString", "getObject" -> value;
				case "wasNull" -> false;
				default -> null;
			};
		});
	}

	static FarmPrincipal principal(long memberId, MemberRole role) {
		try {
			Constructor<FarmPrincipal> c = FarmPrincipal.class.getDeclaredConstructor(long.class, String.class, String.class, String.class, MemberRole.class);
			c.setAccessible(true);
			return c.newInstance(memberId, "login-" + memberId, "{noop}x", "가상 회원 " + memberId, role);
		} catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
	}

	static String normalized(String sql) { return sql.replaceAll("\\s+", " ").trim().toLowerCase(); }
}
