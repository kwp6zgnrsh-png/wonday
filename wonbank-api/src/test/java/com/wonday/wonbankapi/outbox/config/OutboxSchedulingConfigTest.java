package com.wonday.wonbankapi.outbox.config;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import com.wonday.wonbankapi.outbox.service.OutboxPublisher;
import com.wonday.wonbankapi.outbox.service.OutboxRelay;

@DisplayName("outbox 자동 실행 활성화 설정 테스트")
class OutboxSchedulingConfigTest {

	private final OutboxPublisher publisher = mock(OutboxPublisher.class);

	private final ApplicationContextRunner contextRunner = new ApplicationContextRunner().withUserConfiguration(
			OutboxSchedulingConfig.class, OutboxRelay.class)
		.withBean(OutboxPublisher.class, () -> publisher)
		.withPropertyValues("wonbank.outbox.initial-delay-millis=3600000", "wonbank.outbox.poll-interval-millis=1000");

	@Test
	@DisplayName("활성화 설정이 없으면 자동 작업과 전용 스케줄러를 만들지 않는다")
	void disabledByDefault() {
		contextRunner.run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(context).doesNotHaveBean(OutboxRelay.class);
			assertThat(context).doesNotHaveBean("outboxTaskScheduler");

			verifyNoInteractions(publisher);
		});
	}

	@Test
	@DisplayName("enabled=false이면 자동 작업과 전용 스케줄러를 만들지 않는다")
	void disabledWhenConfiguredFalse() {
		contextRunner.withPropertyValues("wonbank.outbox.enabled=false").run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(context).doesNotHaveBean(OutboxRelay.class);
			assertThat(context).doesNotHaveBean("outboxTaskScheduler");

			verifyNoInteractions(publisher);
		});
	}

	@Test
	@DisplayName("enabled=true이면 전용 스케줄러에 자동 작업 한 건을 등록한다")
	void registersScheduledTaskWhenEnabled() {
		contextRunner.withPropertyValues("wonbank.outbox.enabled=true").run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(context).hasSingleBean(OutboxRelay.class);
			assertThat(context).hasBean("outboxTaskScheduler");

			ThreadPoolTaskScheduler scheduler = context.getBean("outboxTaskScheduler", ThreadPoolTaskScheduler.class);

			assertThat(scheduler.getThreadNamePrefix()).isEqualTo("outbox-relay-");

			ScheduledAnnotationBeanPostProcessor processor = context.getBean(
				ScheduledAnnotationBeanPostProcessor.class);

			assertThat(processor.getScheduledTasks()).hasSize(1);

			// 초기 지연 전이므로 실제 발행은 호출되지 않아야 한다.
			verifyNoInteractions(publisher);
		});
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 101})
	@DisplayName("활성화된 작업의 처리 개수가 잘못되면 컨텍스트 기동을 거절한다")
	void rejectsInvalidBatchConfiguration(int batchSize) {
		contextRunner.withPropertyValues("wonbank.outbox.enabled=true", "wonbank.outbox.batch-size=" + batchSize)
			.run(context -> {
				assertThat(context).hasFailed();

				assertThat(context.getStartupFailure()).hasRootCauseInstanceOf(IllegalStateException.class);

				verifyNoInteractions(publisher);
			});
	}
}