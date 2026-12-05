package com.wonday.insurance.assessment;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/* kwp6zgnrsh */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "insurance.assessment.enabled", havingValue = "true")
class WeatherAssessmentResultListener {

	private final WeatherAssessmentResultDecoder decoder;
	private final WeatherAssessmentResultProcessor processor;

	@RabbitListener(id = "weatherAssessmentResultListener", queues = WeatherAssessmentMessaging.RESULT_QUEUE, containerFactory = "weatherAssessmentResultListenerContainerFactory")
	public void receive(Message message) {
		ReceivedWeatherAssessmentResult received = decoder.decode(message);

		// 별도 Bean의 트랜잭션 메서드 호출이다.
		// 이 호출이 정상 반환하면 DB 커밋까지 완료된 상태다.
		WeatherAssessmentResultProcessor.ProcessingOutcome outcome = processor.process(received);

		log.info("기상 계산 결과 처리 완료: requestId={}, outcome={}", received.result().requestId(), outcome);
	}
}