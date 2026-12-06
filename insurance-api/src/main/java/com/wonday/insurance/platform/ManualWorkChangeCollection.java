package com.wonday.insurance.platform;

import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 원래 커서/이벤트 저장 트랜잭션을 사용한다. 페이지 제한에 걸린 근로자는 완료로 보고하지 않는다. */
@Service
@RequiredArgsConstructor
public class ManualWorkChangeCollection {
    private final PlatformLinkRepository links;
    private final WorkChangePollingService polling;
    private final WorkPollingProperties properties;
    private final com.wonday.insurance.activity.OperatorFailureWriter operationalLogs;
    public Result collect() {
        int pages=0, saved=0, completed=0;
        List<Long> remaining=new ArrayList<>(); List<Failure> failures=new ArrayList<>();
        var ids=links.findPollingLinkIds();
        for(long id:ids) {
            try {
                boolean more=true;
                for(int page=0;page<properties.maxPagesPerWorker() && more;page++) {
                    var result=polling.pollPageResult(id);pages++;saved+=result.savedEvents();more=result.hasMore();
                }
                if(more)remaining.add(id);else completed++;
            } catch(RuntimeException error) {
                try { operationalLogs.record("WORK_COLLECTION_FAILURE","LINK",id,null,null,null); }
                catch(RuntimeException ignored) { org.slf4j.LoggerFactory.getLogger(getClass()).warn("Operational log storage unavailable"); }
                failures.add(new Failure(id,error instanceof PlatformVerificationException known ? known.getCode() : "WORK_COLLECTION_FAILED"));
            }
        }
        return new Result(ids.size(),completed,pages,saved,remaining,failures);
    }
    public record Failure(long linkId,String code) {}
    public record Result(int totalLinks,int completedLinks,int pages,int savedEvents,List<Long> remainingLinkIds,List<Failure> failures) {}
}
