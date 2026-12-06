package com.wonday.insurance.claim;

import com.wonday.insurance.member.MemberAccessService;
import com.wonday.insurance.api.ApiTime;
import com.wonday.insurance.platform.ManualWorkChangeCollection;
import com.wonday.insurance.platform.PlatformClaimEvents;
import com.wonday.insurance.platform.PlatformVerificationException;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class ManualCancellationBatchService {
    private final MemberAccessService members;
    private final ManualWorkChangeCollection collection;
    private final PlatformClaimEvents events;
    private final ClaimIntakeService intake;
    private final Clock clock;

    Result run(long admin,LocalDate date) {
        members.requireAdmin(admin);
        if(date==null || date.getYear()<1 || date.getYear()>9999)
            throw new PlatformVerificationException(HttpStatus.BAD_REQUEST,"INVALID_BATCH_DATE","A valid work date is required");
        OffsetDateTime asOf=date.atTime(18,0).atOffset(ZoneOffset.ofHours(9));
        if(asOf.toInstant().isAfter(clock.instant()))
            throw new PlatformVerificationException(HttpStatus.BAD_REQUEST,"BATCH_CUTOFF_NOT_REACHED","The selected date's 18:00 cutoff has not been reached");
        var imported=collection.collect();
        var cutoff=asOf.withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        Map<String,Integer> outcomes=new LinkedHashMap<>(); List<Long> failures=new ArrayList<>();
        List<Long> newClaimIds=new ArrayList<>();
        long after=0;int processed=0;
        // 별도 이벤트 트랜잭션·계약 잠금·기존 중복 제약을 그대로 사용한다.
        for(int page=0;page<100;page++) {
            var ids=events.pendingIdsForDate(date,cutoff,after);
            if(ids.isEmpty())break;
            for(long id:ids) {
                after=id;
                try { var outcome=intake.processForDateDetails(id,date,cutoff);outcomes.merge(outcome.result(),1,Integer::sum);newClaimIds.addAll(outcome.newClaimIds());processed++; }
                catch(RuntimeException error) { failures.add(id); try {events.defer(id);} catch(RuntimeException ignored) { /* 원래 미처리 행은 보존된다. */ } }
            }
        }
        var remaining=events.remainingForDate(date,cutoff);
        boolean more=remaining.total()>0;
        String state=imported.failures().isEmpty() && imported.remainingLinkIds().isEmpty() && failures.isEmpty() && !more ? "COMPLETED" : "PARTIAL";
        return new Result(date,asOf,state,imported,processed,outcomes,failures,more,
            remaining.total(),remaining.retryWaiting(),ApiTime.fromUtc(remaining.nextRetryAt()),List.copyOf(newClaimIds));
    }
    record Result(LocalDate date,OffsetDateTime asOf,String state,ManualWorkChangeCollection.Result collection,
                  int processedEvents,Map<String,Integer> outcomes,List<Long> failedEventIds,boolean hasMoreEvents,
                  int remainingEvents,int retryWaitingEvents,OffsetDateTime nextRetryAt,List<Long> newClaimIds) {}
}
