package com.wonday.insurance.claim;

import com.wonday.insurance.contract.ContractClaimCatalog;
import com.wonday.insurance.platform.PlatformClaimEvents;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 저장된 변경 기록 하나를 판정하고 접수·최초 이력·이벤트 처리 결과를 함께 저장한다. */
@Service
@RequiredArgsConstructor
class ClaimIntakeService {
	private final PlatformClaimEvents events;
	private final ContractClaimCatalog contracts;
	private final ClaimRepository claims;
	private final ClaimHistoryRepository history;
	private final ClaimWeatherStationService stationSelections;
	private final Clock clock;

	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public String process(long eventId) {
		return process(eventId,null,null,null);
	}
	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
	public String processForDate(long eventId, java.time.LocalDate date, LocalDateTime cutoff) {
		return process(eventId,date,cutoff,null);
	}
	@Transactional(propagation = Propagation.REQUIRES_NEW, isolation = Isolation.READ_COMMITTED)
    public Outcome processForDateDetails(long eventId,java.time.LocalDate date,LocalDateTime cutoff) {
        var ids=new java.util.ArrayList<Long>();
        String result=process(eventId,date,cutoff,ids);
        return new Outcome(result,List.copyOf(ids));
    }
    record Outcome(String result,List<Long> newClaimIds) {}
    private String process(long eventId, java.time.LocalDate selectedDate, LocalDateTime cutoff,List<Long> newClaimIds) {
		// 이벤트별 독립 트랜잭션이다. 업무 조건 미충족은 제외로 완료하고 시스템 오류는 예외로 롤백한다.
		PlatformClaimEvents.Event event = events.lockPending(eventId);
		if (event == null) return "ALREADY_PROCESSED";
		if (cutoff != null && !events.withinCutoff(eventId,cutoff)) return "OUTSIDE_BATCH_CUTOFF";
		String excluded = !event.activeLink() ? "INACTIVE_LINK" : !"CANCELLED".equals(event.type())
			? "NOT_CANCELLED" : !"WEATHER".equals(event.reasonCode()) ? "NON_WEATHER_REASON" : null;
		if (excluded != null) {
			// 상세 조회 없이 제외할 수 있다. 수동 처리에서는 저장된 스냅샷으로 날짜가 확인될 때만 집계한다.
			if (selectedDate != null && !events.hasSnapshotWorkDate(event,selectedDate)) return "OUTSIDE_BATCH_SCOPE";
			return finish(eventId,excluded);
		}
		PlatformClaimEvents.Work work = events.verifiedWork(event);
		if (selectedDate != null && !selectedDate.equals(work.workDate())) return "OUTSIDE_SELECTED_WORK_DATE";
		// 전날 00:00부터 시작 직전까지 허용한다. '직전 24시간'이 아닌 약정 작업지의 달력 날짜 기준이다.
		// 신규 약정은 GMT+9를 사용하며, 비교할 때는 전날 자정과 사건·근무 시작 시각을 모두 UTC로 맞춘다.
		LocalDateTime earliestCancellation = work.workDate().minusDays(1).atStartOfDay(ZoneId.of(work.timeZone()))
			.withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
		if (event.occurredAt().isBefore(earliestCancellation) || !event.occurredAt().isBefore(work.startAt())) {
			return finish(eventId, "OUTSIDE_CANCELLATION_WINDOW");
		}
		List<Long> contractIds = contracts.lockCoveredContractIds(event.memberId(), event.occurredAt());
		if (contractIds.isEmpty()) return finish(eventId, "NO_COVERED_CONTRACT");

		LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
		int created = 0;
		for (long contractId : contractIds) {
			// 계약 잠금으로 동시 생성을 직렬화한다. 후속 버전이 와도 기존 심사·지급 상태와 최초 근거는 유지한다.
			if (claims.findByContractIdAndAssignmentId(contractId, event.assignmentId()).isPresent()) continue;
			ClaimCase claim = claims.saveAndFlush(new ClaimCase(contractId, event.assignmentId(), eventId, work.snapshot(), now));
			// flush는 커밋이 아니다. 이력 저장이 실패하면 앞서 저장한 접수도 함께 롤백된다.
			history.saveAndFlush(new ClaimHistory(claim.getId(), now));
			// 접수·이력·관측소 선정을 함께 확정한다. DB 오류/카탈로그 누락은 롤백되어 기존 접수 재시도 경로를 따른다.
			stationSelections.selectForIntake(claim);
			if(newClaimIds!=null)newClaimIds.add(claim.getId());
			created++;
		}
		return finish(eventId, created > 0 ? "RECEIVED" : "ALREADY_RECEIVED");
	}

	private String finish(long eventId, String result) {
		events.complete(eventId, result);
		return result;
	}
}
