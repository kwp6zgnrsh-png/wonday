package com.wonday.insurance.banking;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.net.http.HttpClient;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/* kwp6zgnrsh */
@Tag("integration")
@SpringBootTest(properties = {"insurance.wonbank.enabled=true", "insurance.wonbank.base-url=http://127.0.0.1:18084",
	"insurance.wonbank.service-token=insurance-test-token", "insurance.assessment.enabled=false",
	"insurance.farm.polling.enabled=false", "spring.rabbitmq.password=unused-test-password"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@DisplayName("원뱅킹 HTTP 호출의 트랜잭션 경계 테스트")
class WonbankHttpClientTransactionTest {

	@Autowired
	private WonbankHttpClient client;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@MockitoBean(name = "wonbankJdkHttpClient")
	private HttpClient http;

	@ParameterizedTest(name = "HTTP 메서드={0}")
	@ValueSource(strings = {"GET", "POST"})
	@DisplayName("활성 DB 트랜잭션에서는 HTTP 요청을 보내기 전에 거절한다")
	void rejectsHttpCallInsideTransaction(String method) {
		assertThat(AopUtils.isAopProxy(client)).isTrue();

		TransactionTemplate transaction = new TransactionTemplate(transactionManager);

		assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();

			switch (method) {
				case "GET" -> client.get("/api/internal/transactions/claim-payouts/1");

				case "POST" -> client.post("/api/internal/member-links", "{}");

				default -> throw new IllegalArgumentException("지원하지 않는 테스트 메서드입니다.");
			}
		})).isInstanceOf(IllegalTransactionStateException.class);

		verifyNoInteractions(http);

		assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
	}
}