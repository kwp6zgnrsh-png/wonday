package com.wonday.farm.demo.cancelall;

import java.time.LocalDate;
import java.util.List;
import com.wonday.farm.job.entity.WorkSchedule;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

// 일정을 기준으로 읽어 확정자가 없는 사례도 누락하지 않는다. 전용 표식과 소유자를 함께 검사한다.
@Profile("farm-demo")
public interface DemoWorkCancellationAllRepository extends Repository<WorkSchedule, Long> {
    @Query(value = """
        select schedule.id as workScheduleId, schedule.work_date as workDate, schedule.status as recruitmentStatus
        from work_schedule schedule join job_posting posting on posting.id = schedule.job_posting_id
        where posting.id = :postingId and posting.employer_id = :employerId and posting.title = :marker
        order by schedule.id
        """, nativeQuery = true)
    List<Row> findCases(@Param("employerId") long employerId, @Param("postingId") long postingId, @Param("marker") String marker);

    interface Row {
        long getWorkScheduleId();
        LocalDate getWorkDate();
        String getRecruitmentStatus();
    }
}
