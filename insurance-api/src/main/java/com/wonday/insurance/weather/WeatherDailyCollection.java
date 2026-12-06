package com.wonday.insurance.weather;

import com.wonday.insurance.member.WeatherBatchAccountService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
class WeatherDailyCollection {
	private final GyeonggiStations stations;
	private final WeatherProperties properties;
	private final WeatherBatchAccountService actor;
	private final WeatherCollectionService collecting;
	private final Clock clock;
	private final WeatherDailyRequests requests;
	private final AtomicBoolean running = new AtomicBoolean();

	Result run() {
		return execute(true);
	}
	Result resume() {
		return execute(false);
	}
	private Result execute(boolean registerRound) {
		return execute(registerRound, null);
	}
	Result resumeDate(LocalDate date) { return execute(false, date); }
	private Result execute(boolean registerRound, LocalDate selectedDate) {
		LocalDate day = selectedDate == null ? LocalDate.ofInstant(clock.instant(), ZoneId.of("GMT+9")) : selectedDate;
		if (properties.serviceKey() == null || properties.serviceKey().isBlank()) return new Result(day, 0, 0, 0, true);
		long memberId = actor.memberId();
		// 외부 수집이 진행 중이어도 17:30 회차는 먼저 영속화한다. 이후 resume이 빠짐없이 처리한다.
		if (registerRound) requests.registerScheduled(memberId, day, stations.names().keySet());
		if (!running.compareAndSet(false, true)) return new Result(day, 0, 0, 0, true);
		try {
			int succeeded = 0, failed = 0, deferred = 0;
			// 전날 17:30 이후 자료도 확보해야 선행 강수 구간이 끊기지 않는다. 전날 전체와 당일 현재까지를 각각 읽는다.
			for (var request : selectedDate == null ? requests.pending(memberId) : requests.pendingDate(memberId, day)) {
				// 제외 전에 실행된 요청은 저장 결과로 복구한다. 새 실행이나 외부 재조회는 하지 않는다.
				if (!stations.names().containsKey(request.stationCode())) {
					switch (requests.resolveExcluded(memberId, request)) {
						case SUCCEEDED -> succeeded++;
						case FAILED -> failed++;
						case RUNNING -> deferred++;
					}
					continue;
				}
				try {
					if(requests.reuseRequest(request)){succeeded++;continue;}
					var saved = collecting.collect(memberId, request.stationCode(), request.observationDate(), request.requestKey());
					var ticket = requests.collectionTicket(memberId, request);
					requests.finishRequest(request, true, saved.observationCount() == 0 ? "EMPTY_OBSERVATIONS" : null,
						ticket == null ? null : ticket.jobId(),ticket == null ? null : ticket.attemptId()); succeeded++;
				} catch (RuntimeException error) {
					var weather = error instanceof WeatherException known ? known : null;
					String code = weather == null ? "WEATHER_COLLECTION_FAILED" : weather.getCode();
					Long jobId = weather == null ? null : weather.getJobId(), attemptId = weather == null ? null : weather.getAttemptId();
					boolean inProgress = code.equals("WEATHER_COLLECTION_IN_PROGRESS");
					boolean unknown = inProgress || attemptId == null || code.equals("WEATHER_COLLECTION_STORAGE_UNAVAILABLE");
					if (unknown) {
						String reason = inProgress ? (attemptId == null ? "TARGET_BUSY" : "SAME_REQUEST_RUNNING") : "RESULT_UNCONFIRMED";
						requests.deferRequest(request, reason, code, jobId, attemptId); deferred++;
					} else {
						requests.finishRequest(request, false, code, jobId, attemptId); failed++;
					}
					log.warn("Daily weather collection deferred or failed: run={}, station={}, date={}, code={}", request.runDate(), request.stationCode(), request.observationDate(), code);
				}
			}
			log.info("Daily weather collection checked: date={}, succeeded={}, failed={}, deferred={}", day, succeeded, failed, deferred);
			return new Result(day, succeeded, failed, deferred, false);
		} finally { running.set(false); }
	}
	static String requestKey(LocalDate runDate, String code, LocalDate date) {
		// 서버 재실행·다중 인스턴스도 동일 회차를 재전송한다. 전날 자료의 다음 날 갱신은 별도 회차다.
		return UUID.nameUUIDFromBytes(("weather-daily-v1|" + runDate + "|" + code + "|" + date).getBytes(StandardCharsets.UTF_8)).toString();
	}
	static String scheduledRequestKey(LocalDate runDate, String code, LocalDate date) {
		return UUID.nameUUIDFromBytes(("weather-scheduled-1730-v1|" + runDate + "|" + code + "|" + date).getBytes(StandardCharsets.UTF_8)).toString();
	}
	record Result(LocalDate runDate, int succeeded, int failed, int deferred, boolean skipped) {}
}
