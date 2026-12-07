package com.wonday.insurance.support;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.sql.DataSource;

/**
 * 테스트 클래스 사이의 DB 격리.
 *
 * <p>예전에는 테스트 클래스마다 Spring 컨텍스트와 DB를 새로 만들어 격리했다. 이제 컨텍스트를 공유하므로
 * 클래스가 시작되기 전에 DB를 "컨텍스트가 막 뜬 직후" 상태로 되돌린다.
 * 처음 호출될 때 그 상태(마이그레이션 시드, 시작 시 생성 데이터, AUTO_INCREMENT)를 기록하고,
 * 이후에는 바뀐 테이블만 비우거나 기록해 둔 사본으로 다시 채운다.</p>
 */
final class DatabaseReset {

	private static final String SCHEMA_PREFIX = "insurance_test_";

	private static final Map<String, Baseline> BASELINES = new ConcurrentHashMap<>();

	private DatabaseReset() {
	}

	static void reset(DataSource dataSource) {
		try (Connection connection = dataSource.getConnection()) {
			String schema = connection.getCatalog();

			// 안전장치: 테스트 전용 DB가 아니면 아무것도 하지 않는다.
			if (schema == null || !schema.startsWith(SCHEMA_PREFIX)) {
				return;
			}

			boolean autoCommit = connection.getAutoCommit();
			connection.setAutoCommit(true);

			try (Statement statement = connection.createStatement()) {
				statement.execute("SET SESSION information_schema_stats_expiry = 0");
				statement.execute("SET SESSION lock_wait_timeout = 30");

				Baseline baseline = BASELINES.get(schema);

				try {
					if (baseline == null) {
						BASELINES.put(schema, capture(connection, statement, schema));
					} else {
						restore(connection, statement, schema, baseline);
					}
				} finally {
					// 풀로 돌아가는 연결이 테스트 코드에 영향을 주지 않도록 세션 값을 되돌린다.
					statement.execute("SET SESSION information_schema_stats_expiry = DEFAULT, lock_wait_timeout = DEFAULT");
				}
			} finally {
				connection.setAutoCommit(autoCommit);
			}
		} catch (SQLException exception) {
			throw new IllegalStateException("테스트 DB를 초기 상태로 되돌리지 못했습니다.", exception);
		}
	}

	private static Baseline capture(Connection connection, Statement statement, String schema) throws SQLException {
		Map<String, Long> autoIncrements = autoIncrements(connection, schema);
		List<String> tables = new ArrayList<>(autoIncrements.keySet());
		Map<String, Boolean> nonEmpty = nonEmpty(statement, schema, tables);

		List<String> seeded = tables.stream().filter(table -> Boolean.TRUE.equals(nonEmpty.get(table))).toList();

		Map<String, String> columns = new HashMap<>();
		Map<String, Long> checksums = Map.of();
		String copySchema = null;

		if (!seeded.isEmpty()) {
			copySchema = SCHEMA_PREFIX + "bl_" + UUID.nameUUIDFromBytes(schema.getBytes(StandardCharsets.UTF_8))
				.toString()
				.replace("-", "");

			statement.execute("DROP DATABASE IF EXISTS " + quote(copySchema));
			statement.execute("CREATE DATABASE " + quote(copySchema));
			TestDatabase.trackDatabase(copySchema);

			for (String table : seeded) {
				String insertable = insertableColumns(connection, schema, table);

				statement.execute(
					"CREATE TABLE " + quote(copySchema, table) + " LIKE " + quote(schema, table));
				statement.execute("INSERT INTO " + quote(copySchema, table) + " (" + insertable + ") SELECT "
					+ insertable + " FROM " + quote(schema, table));

				columns.put(table, insertable);
			}

			checksums = checksums(statement, schema, seeded);
		}

		return new Baseline(autoIncrements, Set.copyOf(seeded), copySchema, columns, checksums);
	}

	private static void restore(Connection connection, Statement statement, String schema, Baseline baseline)
		throws SQLException {
		Map<String, Long> current = autoIncrements(connection, schema);

		List<String> tables = baseline.autoIncrements().keySet().stream().filter(current::containsKey).toList();
		List<String> plain = tables.stream().filter(table -> !baseline.seeded().contains(table)).toList();
		List<String> seeded = tables.stream().filter(baseline.seeded()::contains).toList();

		Map<String, Boolean> nonEmpty = nonEmpty(statement, schema, plain);
		Map<String, Long> checksums = seeded.isEmpty() ? Map.of() : checksums(statement, schema, seeded);

		List<String> truncate = new ArrayList<>();
		List<String> reseed = new ArrayList<>();

		for (String table : tables) {
			boolean autoIncrementChanged = !Objects.equals(current.get(table), baseline.autoIncrements().get(table));

			if (baseline.seeded().contains(table)) {
				if (autoIncrementChanged || !Objects.equals(checksums.get(table), baseline.checksums().get(table))) {
					reseed.add(table);
				}
			} else if (autoIncrementChanged || Boolean.TRUE.equals(nonEmpty.get(table))) {
				truncate.add(table);
			}
		}

		if (truncate.isEmpty() && reseed.isEmpty()) {
			return;
		}

		statement.execute("SET FOREIGN_KEY_CHECKS = 0");

		try {
			for (String table : truncate) {
				statement.execute("TRUNCATE TABLE " + quote(schema, table));
			}

			for (String table : reseed) {
				String insertable = baseline.columns().get(table);

				statement.execute("TRUNCATE TABLE " + quote(schema, table));
				statement.execute("INSERT INTO " + quote(schema, table) + " (" + insertable + ") SELECT " + insertable
					+ " FROM " + quote(baseline.copySchema(), table));
			}
		} finally {
			statement.execute("SET FOREIGN_KEY_CHECKS = 1");
		}
	}

	// AUTO_INCREMENT가 없는 테이블은 null 값으로 들어간다.
	private static Map<String, Long> autoIncrements(Connection connection, String schema) throws SQLException {
		Map<String, Long> result = new LinkedHashMap<>();

		try (PreparedStatement query = connection.prepareStatement("""
			SELECT table_name, auto_increment
			FROM information_schema.tables
			WHERE table_schema = ? AND table_type = 'BASE TABLE' AND table_name <> 'flyway_schema_history'
			ORDER BY table_name
			""")) {
			query.setString(1, schema);

			try (ResultSet rows = query.executeQuery()) {
				while (rows.next()) {
					long value = rows.getLong(2);
					result.put(rows.getString(1), rows.wasNull() ? null : value);
				}
			}
		}

		return result;
	}

	private static Map<String, Boolean> nonEmpty(Statement statement, String schema, List<String> tables)
		throws SQLException {
		Map<String, Boolean> result = new HashMap<>();

		if (tables.isEmpty()) {
			return result;
		}

		StringBuilder sql = new StringBuilder();

		for (int index = 0; index < tables.size(); index++) {
			if (index > 0) {
				sql.append(" UNION ALL ");
			}

			sql.append("SELECT ")
				.append(index)
				.append(", EXISTS(SELECT 1 FROM ")
				.append(quote(schema, tables.get(index)))
				.append(")");
		}

		try (ResultSet rows = statement.executeQuery(sql.toString())) {
			while (rows.next()) {
				result.put(tables.get(rows.getInt(1)), rows.getBoolean(2));
			}
		}

		return result;
	}

	private static Map<String, Long> checksums(Statement statement, String schema, List<String> tables)
		throws SQLException {
		Map<String, Long> result = new HashMap<>();
		StringBuilder sql = new StringBuilder("CHECKSUM TABLE ");

		for (int index = 0; index < tables.size(); index++) {
			if (index > 0) {
				sql.append(", ");
			}

			sql.append(quote(schema, tables.get(index)));
		}

		try (ResultSet rows = statement.executeQuery(sql.toString())) {
			while (rows.next()) {
				String qualified = rows.getString(1);
				long checksum = rows.getLong(2);
				result.put(qualified.substring(qualified.indexOf('.') + 1), rows.wasNull() ? null : checksum);
			}
		}

		return result;
	}

	// 생성 열(GENERATED)은 값을 직접 넣을 수 없으므로 제외한다. DEFAULT_GENERATED 열은 포함한다.
	private static String insertableColumns(Connection connection, String schema, String table) throws SQLException {
		List<String> columns = new ArrayList<>();

		try (PreparedStatement query = connection.prepareStatement("""
			SELECT column_name
			FROM information_schema.columns
			WHERE table_schema = ? AND table_name = ?
			  AND extra NOT LIKE '%VIRTUAL GENERATED%' AND extra NOT LIKE '%STORED GENERATED%'
			ORDER BY ordinal_position
			""")) {
			query.setString(1, schema);
			query.setString(2, table);

			try (ResultSet rows = query.executeQuery()) {
				while (rows.next()) {
					columns.add(quote(rows.getString(1)));
				}
			}
		}

		return String.join(", ", columns);
	}

	private static String quote(String schema, String table) {
		return quote(schema) + "." + quote(table);
	}

	private static String quote(String identifier) {
		return "`" + identifier.replace("`", "``") + "`";
	}

	private record Baseline(Map<String, Long> autoIncrements, Set<String> seeded, String copySchema,
							Map<String, String> columns, Map<String, Long> checksums) {
	}
}
