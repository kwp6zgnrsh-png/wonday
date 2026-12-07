package com.wonday.insurance.assessment;

import static org.mockito.Mockito.mock;

import java.time.Clock;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import com.wonday.insurance.member.MemberAccessService;
import com.wonday.insurance.weather.WeatherDailyRainfallCollector;

import jakarta.persistence.EntityManager;
import tools.jackson.databind.ObjectMapper;

/**
 * 기상 계산 통합 테스트 공통 빈.
 *
 * <p>테스트 기본값은 insurance.assessment.enabled=false 라서 계산 요청·결과 처리 빈이 만들어지지 않는다.
 * RabbitMQ 없이 DB 경계만 검증하도록 필요한 빈을 직접 등록한다. 예전에는 테스트 클래스마다 따로 두던 설정을
 * 하나로 합쳐 같은 Spring 컨텍스트를 재사용한다.</p>
 */
@TestConfiguration(proxyBeanMethods = false)
class AssessmentTestConfiguration {

	static final String MODEL_VERSION = "FrozenECOD_training_frozen_v1";

	@Bean
	WeatherAssessmentRequestService assessmentTestRequests(MemberAccessService members,
		WeatherAssessmentClaimReader claimReader, WeatherAssessmentRequestFactory requestFactory,
		WeatherAssessmentJobRepository jobs, WeatherAssessmentOutboxRepository events, WeatherAssessmentJson json,
		Clock clock) {
		return new WeatherAssessmentRequestService(members, claimReader, requestFactory, jobs, events, json, clock,
			MODEL_VERSION);
	}

	@Bean
	WeatherAssessmentResultProcessor assessmentTestProcessor(WeatherAssessmentJobRepository jobs,
		WeatherRiskAssessmentRepository assessments, WeatherAssessmentClaimReader claimReader,
		WeatherAssessmentResultValidator validator, WeatherAssessmentJson json, ObjectMapper objectMapper,
		EntityManager entityManager, Clock clock) {
		return new WeatherAssessmentResultProcessor(jobs, assessments, claimReader, validator, json, objectMapper,
			entityManager, clock);
	}

	@Bean
	WeatherAssessmentAdminApi assessmentTestAdminApi(WeatherAssessmentCancellationService cancellations) {
		// 종료(취소) 경로만 검증한다. 생성·조회 경로는 mock 처리한다.
		return new WeatherAssessmentAdminApi(mock(WeatherAssessmentRequestFacade.class),
			mock(WeatherAssessmentJobQueryService.class), cancellations);
	}

	@Bean
	WeatherAssessmentRequestFacade assessmentTestFacade(WeatherAssessmentPreparationService preparation,
		WeatherDailyRainfallCollector collector, WeatherAssessmentRequestService requests) {
		return new WeatherAssessmentRequestFacade(preparation, collector, requests);
	}
}
