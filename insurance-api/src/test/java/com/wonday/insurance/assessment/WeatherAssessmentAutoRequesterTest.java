package com.wonday.insurance.assessment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.wonday.insurance.assessment.WeatherAssessmentAutoRequestCandidates.Candidate;

/* kwp6zgnrsh */
@DisplayName("위험지수 자동 계산 요청 판정 테스트")
class WeatherAssessmentAutoRequesterTest {

	private static final String CODE = "486803A001";
	private static final LocalDate WORK_DATE = LocalDate.of(2026, 12, 4);
	// 2026-12-04 17:00 KST
	private static final Instant WINDOW_END = Instant.parse("2026-12-04T08:00:00Z");

	private WeatherAssessmentAutoRequestCandidates candidates;
	private WeatherAssessmentObservationRepository observations;
	private WeatherAssessmentRequestFacade requests;
	private WeatherAssessmentSystemActor actor;

	@BeforeEach
	void setUp() {
		candidates = mock(WeatherAssessmentAutoRequestCandidates.class);
		observations = mock(WeatherAssessmentObservationRepository.class);
		requests = mock(WeatherAssessmentRequestFacade.class);
		actor = mock(WeatherAssessmentSystemActor.class);
		when(actor.memberId()).thenReturn(900L);
		when(requests.create(anyLong(), anyLong(), anyString())).thenReturn(
			new WeatherAssessmentRequestService.Creation(null, true));
	}

	@Test
	@DisplayName("근무일 계산 구간(17:00)이 끝나기 전에는 요청하지 않는다")
	void waitsForWindowEnd() {
		givenCandidates(candidate(1, "RAIN"));
		givenSources(WORK_DATE.minusDays(1), WORK_DATE);

		assertThat(requester(WINDOW_END.minusSeconds(1), 20).requestReady()).isZero();
		verify(requests, never()).create(anyLong(), anyLong(), anyString());
	}

	@Test
	@DisplayName("강수·강풍(R1)은 전날과 근무일 관측 원본이 모두 정규화돼야 요청한다")
	void r1NeedsPreviousAndWorkDay() {
		givenCandidates(candidate(1, "WIND"));
		givenSources(WORK_DATE);

		assertThat(requester(WINDOW_END, 20).requestReady()).isZero();

		givenSources(WORK_DATE.minusDays(1), WORK_DATE);

		assertThat(requester(WINDOW_END, 20).requestReady()).isEqualTo(1);
		verify(requests).create(900L, 1L, AssessmentRequestIds.automatic(1L));
	}

	@Test
	@DisplayName("폭염(R2)은 근무일 관측 원본만 확인한다")
	void r2NeedsWorkDayOnly() {
		givenCandidates(candidate(2, "HEAT"));
		givenSources(WORK_DATE);

		assertThat(requester(WINDOW_END, 20).requestReady()).isEqualTo(1);
		verify(requests).create(900L, 2L, AssessmentRequestIds.automatic(2L));
	}

	@Test
	@DisplayName("계산할 수 없는 자료 오류는 다음 주기에 반복하지 않고, 일시 오류는 다시 시도한다")
	void skipsPermanentErrorsAndRetriesTransientOnes() {
		givenCandidates(candidate(1, "RAIN"), candidate(2, "RAIN"), candidate(3, "RAIN"));
		givenSources(WORK_DATE.minusDays(1), WORK_DATE);
		when(requests.create(900L, 1L, AssessmentRequestIds.automatic(1L))).thenThrow(
			new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "UNSUPPORTED_WORK_WINDOW", "unsupported"));
		when(requests.create(900L, 2L, AssessmentRequestIds.automatic(2L))).thenThrow(new IllegalStateException("rainfall"));
		when(requests.create(900L, 3L, AssessmentRequestIds.automatic(3L))).thenThrow(
			new WeatherAssessmentRequestException(HttpStatus.CONFLICT, "ASSESSMENT_SOURCE_CHANGED", "changed"));

		WeatherAssessmentAutoRequester requester = requester(WINDOW_END, 20);

		assertThat(requester.requestReady()).isZero();
		assertThat(requester.requestReady()).isZero();

		verify(requests, times(1)).create(900L, 1L, AssessmentRequestIds.automatic(1L));
		verify(requests, times(2)).create(900L, 2L, AssessmentRequestIds.automatic(2L));
		verify(requests, times(2)).create(900L, 3L, AssessmentRequestIds.automatic(3L));
	}

	@Test
	@DisplayName("기상 사유나 근무일이 없으면 요청하지 않고 시스템 계정도 만들지 않는다")
	void ignoresUnsupportedClaims() {
		givenCandidates(new Candidate(1, CODE, "2026-12-04", "OTHER"), new Candidate(2, CODE, null, "RAIN"),
			new Candidate(3, CODE, "not-a-date", "RAIN"));

		assertThat(requester(WINDOW_END, 20).requestReady()).isZero();
		verify(actor, never()).memberId();
		verify(requests, never()).create(anyLong(), anyLong(), anyString());
	}

	@Test
	@DisplayName("한 주기의 요청 수는 묶음 크기를 넘지 않고 후보는 넉넉히 읽는다")
	void respectsBatchSize() {
		givenCandidates(candidate(1, "HEAT"), candidate(2, "HEAT"), candidate(3, "HEAT"));
		givenSources(WORK_DATE);

		assertThat(requester(WINDOW_END, 2).requestReady()).isEqualTo(2);
		verify(candidates).find(20);
		verify(requests, never()).create(anyLong(), eq(3L), anyString());
		verify(actor, times(1)).memberId();
	}

	@Test
	@DisplayName("이미 같은 요청이 있으면(재처리) 새로 만든 요청으로 세지 않는다")
	void replayIsNotCounted() {
		givenCandidates(candidate(1, "HEAT"));
		givenSources(WORK_DATE);
		when(requests.create(anyLong(), anyLong(), anyString())).thenReturn(new WeatherAssessmentRequestService.Creation(null, false));

		assertThat(requester(WINDOW_END, 20).requestReady()).isZero();
	}

	@Test
	@DisplayName("묶음 크기는 1~200만 허용한다")
	void validatesBatchSize() {
		assertThatThrownBy(() -> requester(WINDOW_END, 0)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> requester(WINDOW_END, 201)).isInstanceOf(IllegalArgumentException.class);
	}

	private WeatherAssessmentAutoRequester requester(Instant now, int batchSize) {
		return new WeatherAssessmentAutoRequester(candidates, observations, requests, actor,
			Clock.fixed(now, ZoneOffset.UTC), batchSize);
	}

	private void givenCandidates(Candidate... values) {
		when(candidates.find(anyInt())).thenReturn(List.of(values));
	}

	private void givenSources(LocalDate... dates) {
		when(observations.findSuccessfulSourceIds(eq(CODE), any(), eq(WeatherAssessmentObservationReader.NORMALIZATION_VERSION),
			any())).thenReturn(List.of());

		for (LocalDate date : dates) {
			when(observations.findSuccessfulSourceIds(eq(CODE), eq(date),
				eq(WeatherAssessmentObservationReader.NORMALIZATION_VERSION), any())).thenReturn(List.of(10L));
		}
	}

	private static Candidate candidate(long claimId, String reason) {
		return new Candidate(claimId, CODE, WORK_DATE.toString(), reason);
	}
}
