package com.wonday.farm.member.identity.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Set;
import java.util.stream.Stream;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationInfoService;
import org.flywaydb.core.api.MigrationState;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.MockedStatic;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;

// CLI의 사전 검증만 검사한다. main/System.exit, 환경변수, 실제 이관 DB에는 접근하지 않는다.
@DisplayName("식별정보 이관 명령의 옵션과 선행 마이그레이션 검증 단위 테스트")
class MemberIdentityMigrationCommandTest {

	@Test
	@DisplayName("명시적인 apply가 없으면 미리보기이며 확인한 ID 목록은 불변이다")
	void defaultsToReadOnlyPreview() {
		Object options = parse("--confirmed-domestic-member-ids=1,2,9223372036854775807");
		Object ids = ReflectionTestUtils.getField(options, "ids");
		assertThat(ids).isEqualTo(Set.of(1L, 2L, Long.MAX_VALUE));
		assertThat(ReflectionTestUtils.getField(options, "apply")).isEqualTo(false);
		assertThatThrownBy(() -> ((Set<?>)ids).clear()).isInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	@DisplayName("apply는 ID 목록 앞이나 뒤에 있어도 명시적 적용으로 해석한다")
	void acceptsApplyInEitherOrder() {
		for (String[] args : new String[][] {{"--apply", "--confirmed-domestic-member-ids=7"},
			{"--confirmed-domestic-member-ids=7", "--apply"}}) {
			Object options = parse(args);
			assertThat(ReflectionTestUtils.getField(options, "apply")).isEqualTo(true);
			assertThat(ReflectionTestUtils.getField(options, "ids")).isEqualTo(Set.of(7L));
		}
	}

	@ParameterizedTest
	@MethodSource("invalidOptions")
	@DisplayName("누락·중복·범위 초과·알 수 없는 옵션은 DB 설정 전에 거절한다")
	void rejectsInvalidOptions(String[] args, String expectedMessage) {
		assertThatThrownBy(() -> parse(args)).isInstanceOf(MemberIdentityMigrationException.class)
			.hasMessageContaining(expectedMessage).hasNoCause();
	}

	static Stream<Arguments> invalidOptions() {
		Stream<Arguments> invalidIds = Stream.of("", "0", "-1", "01", "1,", ",1", "1,,2", "1,1", "1, 2",
			"1e2", "0x10", "9223372036854775808", "10000000000000000000")
			.map(value -> Arguments.of(new String[] {"--confirmed-domestic-member-ids=" + value},
				value.equals("1,1") ? "중복" : value.equals("9223372036854775808") ? "범위" : "ID"));
		return Stream.concat(invalidIds, Stream.of(
			Arguments.of(new String[0], "목록"), Arguments.of(new String[] {"--apply"}, "목록"),
			Arguments.of(new String[] {"--apply", "--apply"}, "중복"),
			Arguments.of(new String[] {"--confirmed-domestic-member-ids=1", "--confirmed-domestic-member-ids=2"}, "한 번"),
			Arguments.of(new String[] {"--unknown=1"}, "허용되지")));
	}

	@Test
	@DisplayName("V7·V8의 성공 이력만 조회하고 migrate·repair·clean을 실행하지 않는다")
	void onlyReadsSuccessfulPrerequisites() {
		assertHistoryAccepted(history("7", "V7__add_work_location_coordinates.sql", MigrationState.SUCCESS),
			history("8", "V8__add_member_identity_storage.sql", MigrationState.SUCCESS));
	}

	@ParameterizedTest
	@CsvSource({"7,V7__wrong.sql,SUCCESS", "8,V8__wrong.sql,SUCCESS", "7,V7__add_work_location_coordinates.sql,PENDING",
		"8,V8__add_member_identity_storage.sql,PENDING", "9,V8__add_member_identity_storage.sql,SUCCESS"})
	@DisplayName("파일명·버전·성공 상태 중 하나라도 다르면 이관을 시작하지 않는다")
	void rejectsUnverifiedPrerequisite(String version, String script, MigrationState state) {
		MigrationInfo validOther = version.equals("7")
			? history("8", "V8__add_member_identity_storage.sql", MigrationState.SUCCESS)
			: history("7", "V7__add_work_location_coordinates.sql", MigrationState.SUCCESS);
		withHistory(new MigrationInfo[] {validOther, history(version, script, state)}, false);
	}

	@Test
	@DisplayName("선행 이력이 비어 있으면 자동으로 스키마를 변경하지 않고 거절한다")
	void rejectsMissingHistory() {
		withHistory(new MigrationInfo[0], false);
	}

	private static Object parse(String... arguments) {
		return ReflectionTestUtils.invokeMethod(MemberIdentityMigrationCommand.class, "parseOptions", (Object)arguments);
	}

	private static MigrationInfo history(String version, String script, MigrationState state) {
		MigrationInfo info = mock(MigrationInfo.class);
		when(info.getVersion()).thenReturn(MigrationVersion.fromVersion(version));
		when(info.getScript()).thenReturn(script);
		when(info.getState()).thenReturn(state);
		return info;
	}

	private static void assertHistoryAccepted(MigrationInfo... history) {
		withHistory(history, true);
	}

	private static void withHistory(MigrationInfo[] history, boolean accepted) {
		DriverManagerDataSource source = new DriverManagerDataSource();
		FluentConfiguration configuration = mock(FluentConfiguration.class);
		Flyway flyway = mock(Flyway.class);
		MigrationInfoService info = mock(MigrationInfoService.class);
		try (MockedStatic<Flyway> factory = mockStatic(Flyway.class)) {
			factory.when(Flyway::configure).thenReturn(configuration);
			when(configuration.dataSource(source)).thenReturn(configuration);
			when(configuration.load()).thenReturn(flyway);
			when(flyway.info()).thenReturn(info);
			when(info.applied()).thenReturn(history);
			if (accepted) {
				ReflectionTestUtils.invokeMethod(MemberIdentityMigrationCommand.class, "requireMigrations", source);
			} else {
				assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(MemberIdentityMigrationCommand.class,
					"requireMigrations", source)).isInstanceOf(MemberIdentityMigrationException.class)
					.hasMessageContaining("V7").hasMessageContaining("V8");
			}
			verify(flyway, never()).migrate();
			verify(flyway, never()).repair();
			verify(flyway, never()).clean();
		}
	}
}
