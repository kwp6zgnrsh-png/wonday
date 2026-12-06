package com.wonday.insurance.support;

import java.net.URI;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.NullMarked;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

/* kwp6zgnrsh */
@NullMarked
public final class TestMySqlContextCustomizerFactory implements ContextCustomizerFactory {

	@Override
	public ContextCustomizer createContextCustomizer(Class<?> testClass,
		List<ContextConfigurationAttributes> configAttributes) {
		return MySqlCustomizer.INSTANCE;
	}

	static String databaseName(String jdbcUrl) {
		if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:mysql://")) {
			throw invalidUrl();
		}

		try {
			URI uri = URI.create(jdbcUrl.substring("jdbc:".length()));

			String path = uri.getRawPath();

			if (path == null || !path.startsWith("/")) {
				throw invalidUrl();
			}

			String databaseName = path.substring(1);

			TestDatabase.validateName(databaseName);

			return databaseName;
		} catch (IllegalArgumentException exception) {
			throw invalidUrl();
		}
	}

	private static IllegalArgumentException invalidUrl() {
		return new IllegalArgumentException("보험 테스트 전용 MySQL DB 설정이 필요합니다.");
	}

	/* kwp6zgnrsh */
	private enum MySqlCustomizer implements ContextCustomizer {
		INSTANCE;

		@Override
		public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration mergedConfig) {
			String configuredUrl = context.getEnvironment().getProperty("spring.datasource.url");

			if (configuredUrl == null || !configuredUrl.startsWith("jdbc:mysql:")) {
				return;
			}

			// 기존 설정에서는 DB 이름만 사용한다.
			// 원래 호스트·포트·계정으로는 접속하지 않는다.
			String databaseName = databaseName(configuredUrl);

			TestDatabase database = TestDatabase.create(databaseName);

			Map<String, Object> properties = Map.of("spring.datasource.url", database.getJdbcUrl(),

				"spring.datasource.username", database.getUsername(),

				"spring.datasource.password", database.getPassword());

			context.getEnvironment()
				.getPropertySources()
				.addFirst(new MapPropertySource("insurance-testcontainers-mysql", properties));
		}
	}
}