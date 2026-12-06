package com.wonday.insurance.premium;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/* kwp6zgnrsh */
@DisplayName("보험료 전용 스케줄러 설정 및 실행 단위 테스트")
class PremiumPaymentSchedulingTest {

	private PremiumPaymentBatchService batches;
	private ApplicationContextRunner runner;

	@BeforeEach
	void setUp() {
		batches = mock(PremiumPaymentBatchService.class);

		runner = new ApplicationContextRunner()
			.withUserConfiguration(
				PremiumPaymentSchedulingConfiguration.class,
				PremiumAutomaticPaymentRelay.class,
				PremiumPaymentConfirmationRelay.class
			)
			.withBean(PremiumPaymentBatchService.class, () -> batches)
			.withPropertyValues(
				// 설정 검증 도중 실제 배치가 실행되지 않도록 충분히 늦춘다.
				"insurance.premium.auto-payment-initial-delay-ms=3600000",
				"insurance.premium.confirmation-initial-delay-ms=3600000"
			);
	}

	@Test
	@DisplayName("활성화 설정이 없으면 두 작업과 전용 스케줄러를 등록하지 않는다")
	void disablesBothByDefault() {
		runner.run(context -> {
			assertThat(context).hasNotFailed();

			assertThat(context)
				.doesNotHaveBean(PremiumAutomaticPaymentRelay.class)
				.doesNotHaveBean(PremiumPaymentConfirmationRelay.class)
				.doesNotHaveBean("premiumAutomaticPaymentScheduler")
				.doesNotHaveBean("premiumConfirmationScheduler");

			ScheduledAnnotationBeanPostProcessor scheduling =
				context.getBean(ScheduledAnnotationBeanPostProcessor.class);

			assertThat(scheduling.getScheduledTasks()).isEmpty();

			verifyNoInteractions(batches);
		});
	}

	@ParameterizedTest
	@CsvSource({
		"false, false",
		"true, false",
		"false, true",
		"true, true"
	})
	@DisplayName("자동출금과 거래 확인 작업은 각각의 설정으로 독립적으로 등록된다")
	void registersEachTaskIndependently(
		boolean automaticEnabled,
		boolean confirmationEnabled
	) {
		runner.withPropertyValues(
			"insurance.premium.auto-payment-enabled=" + automaticEnabled,
			"insurance.premium.confirmation-enabled=" + confirmationEnabled
		).run(context -> {
			assertThat(context).hasNotFailed();

			assertThat(
				context.containsBean("premiumAutomaticPaymentScheduler")
			).isEqualTo(automaticEnabled);

			assertThat(
				context.containsBean("premiumConfirmationScheduler")
			).isEqualTo(confirmationEnabled);

			assertThat(
				context.getBeansOfType(PremiumAutomaticPaymentRelay.class)
			).hasSize(automaticEnabled ? 1 : 0);

			assertThat(
				context.getBeansOfType(PremiumPaymentConfirmationRelay.class)
			).hasSize(confirmationEnabled ? 1 : 0);

			int expectedTaskCount =
				(automaticEnabled ? 1 : 0)
					+ (confirmationEnabled ? 1 : 0);

			ScheduledAnnotationBeanPostProcessor scheduling =
				context.getBean(ScheduledAnnotationBeanPostProcessor.class);

			assertThat(scheduling.getScheduledTasks())
				.hasSize(expectedTaskCount);

			verifyNoInteractions(batches);
		});
	}

	@Test
	@DisplayName("두 작업은 서로 다른 단일 스레드 스케줄러를 사용한다")
	void usesSeparateSchedulers() {
		runner.withPropertyValues(
			"insurance.premium.auto-payment-enabled=true",
			"insurance.premium.confirmation-enabled=true"
		).run(context -> {
			assertThat(context).hasNotFailed();

			ThreadPoolTaskScheduler automatic = context.getBean(
				"premiumAutomaticPaymentScheduler",
				ThreadPoolTaskScheduler.class
			);

			ThreadPoolTaskScheduler confirmation = context.getBean(
				"premiumConfirmationScheduler",
				ThreadPoolTaskScheduler.class
			);

			assertThat(automatic).isNotSameAs(confirmation);

			assertThat(automatic.getScheduledThreadPoolExecutor()
				.getCorePoolSize()).isEqualTo(1);

			assertThat(confirmation.getScheduledThreadPoolExecutor()
				.getCorePoolSize()).isEqualTo(1);

			assertThat(automatic.getThreadNamePrefix())
				.isEqualTo("premium-auto-payment-");

			assertThat(confirmation.getThreadNamePrefix())
				.isEqualTo("premium-confirmation-");
		});
	}

	@Test
	@DisplayName("자동출금 작업은 신규 자동출금 배치만 호출한다")
	void delegatesAutomaticPaymentBatch() {
		PremiumAutomaticPaymentRelay relay =
			new PremiumAutomaticPaymentRelay(batches);

		relay.run();

		verify(batches).processAutomaticPayments();
		verifyNoMoreInteractions(batches);
	}

	@Test
	@DisplayName("거래 확인 작업은 기존 거래 확인 배치만 호출한다")
	void delegatesConfirmationBatch() {
		PremiumPaymentConfirmationRelay relay =
			new PremiumPaymentConfirmationRelay(batches);

		relay.run();

		verify(batches).processConfirmations();
		verifyNoMoreInteractions(batches);
	}

	@Test
	@DisplayName("자동출금 배치가 실패해도 다음 호출에서 다시 실행한다")
	void runsAutomaticBatchAgainAfterFailure() {
		PremiumAutomaticPaymentRelay relay =
			new PremiumAutomaticPaymentRelay(batches);

		doThrow(new IllegalStateException("합성 자동출금 배치 실패"))
			.doNothing()
			.when(batches)
			.processAutomaticPayments();

		assertThatCode(relay::run).doesNotThrowAnyException();
		assertThatCode(relay::run).doesNotThrowAnyException();

		verify(batches, times(2)).processAutomaticPayments();
		verifyNoMoreInteractions(batches);
	}

	@Test
	@DisplayName("거래 확인 배치가 실패해도 다음 호출에서 다시 실행한다")
	void runsConfirmationBatchAgainAfterFailure() {
		PremiumPaymentConfirmationRelay relay =
			new PremiumPaymentConfirmationRelay(batches);

		doThrow(new IllegalStateException("합성 거래 확인 배치 실패"))
			.doNothing()
			.when(batches)
			.processConfirmations();

		assertThatCode(relay::run).doesNotThrowAnyException();
		assertThatCode(relay::run).doesNotThrowAnyException();

		verify(batches, times(2)).processConfirmations();
		verifyNoMoreInteractions(batches);
	}

	@Test
	@DisplayName("종료 요청된 스레드에서는 두 작업 모두 배치를 호출하지 않는다")
	void skipsExecutionWhenInterrupted() {
		PremiumAutomaticPaymentRelay automatic =
			new PremiumAutomaticPaymentRelay(batches);

		PremiumPaymentConfirmationRelay confirmation =
			new PremiumPaymentConfirmationRelay(batches);

		try {
			Thread.currentThread().interrupt();

			automatic.run();
			confirmation.run();
		} finally {
			Thread.interrupted();
		}

		verifyNoInteractions(batches);
	}
}