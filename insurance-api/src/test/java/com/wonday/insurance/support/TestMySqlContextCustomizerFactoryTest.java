package com.wonday.insurance.support;

import static org.assertj.core.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextCustomizer;

/* kwp6zgnrsh */
@DisplayName("보험 테스트 MySQL 설정 보호 조건 단위 테스트")
class TestMySqlContextCustomizerFactoryTest {

	@ParameterizedTest(name = "허용할 DB 이름={0}")
	@ValueSource(strings = {"insurance_test_11111111-2222-4333-8444-555555555555",
		"insurance_test_wobs_11111111-2222-4333-8444-555555555555",
		"insurance_test_pub_admin_11111111222243338444555555555555",
		"insurance_test_terms_recovery_11111111222243338444555555555555"})
	@DisplayName("기존 테스트 DB 이름을 변경하지 않고 추출한다")
	void extractsTestDatabaseName(String name) {
		String url = "jdbc:mysql://127.0.0.1:3306/" + name + "?createDatabaseIfNotExist=true";

		assertThat(TestMySqlContextCustomizerFactory.databaseName(url)).isEqualTo(name);
	}

	@ParameterizedTest(name = "거절할 DB 이름={0}")
	@ValueSource(strings = {"insurance_db", "wonday_insurance", "wonbank_db", "farm_db", "mysql", "insurance_test",
		"insurance_test_", "insurance_test_bad/name", "insurance_test_bad`name", "insurance_test_bad name"})
	@DisplayName("서비스 DB나 잘못된 이름을 테스트 DB로 사용하지 않는다")
	void rejectsNonTestDatabaseName(String name) {
		assertThatThrownBy(() -> TestDatabase.validateName(name)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest(name = "거절할 JDBC URL={0}")
	@ValueSource(strings = {"", "jdbc:mysql://127.0.0.1:3306/", "jdbc:mysql://127.0.0.1:3306/insurance_db",
		"jdbc:mysql://127.0.0.1:3306/insurance_test_bad%60name", "jdbc:postgresql://127.0.0.1/insurance_test_example",
		"not-a-jdbc-url"})
	@DisplayName("테스트 전용 DB를 추출할 수 없는 URL은 거절한다")
	void rejectsInvalidUrl(String url) {
		assertThatThrownBy(() -> TestMySqlContextCustomizerFactory.databaseName(url)).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("DB 이름은 MySQL의 64자 제한을 지킨다")
	void checksDatabaseNameLength() {
		String maximumLength = "insurance_test_" + "a".repeat(49);

		assertThat(maximumLength).hasSize(64);

		TestDatabase.validateName(maximumLength);

		assertThatThrownBy(() -> TestDatabase.validateName(maximumLength + "a")).isInstanceOf(
			IllegalArgumentException.class);
	}

	@Test
	@DisplayName("같은 공통 설정은 컨텍스트 캐시 키를 불필요하게 분리하지 않는다")
	void reusesEqualCustomizer() {
		TestMySqlContextCustomizerFactory factory = new TestMySqlContextCustomizerFactory();

		ContextCustomizer first = factory.createContextCustomizer(TestMySqlContextCustomizerFactoryTest.class,
			List.of());

		ContextCustomizer second = factory.createContextCustomizer(TestDatabase.class, List.of());

		assertThat(first).isSameAs(second);
		assertThat(first.hashCode()).isEqualTo(second.hashCode());
	}
}