package com.wonday.farm.demo.changereason;

import java.time.LocalDate;
import java.util.List;
import com.wonday.farm.work.entity.WorkAssignment;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

// CHANGE-04 전용 공고·고용주·가상 근로자가 모두 일치하는 사례만 읽는다.
@Profile("farm-demo")
public interface DemoWorkChangeReasonRepository extends Repository<WorkAssignment, Long> {
    @Query(value = """
        select assignment.id as assignmentId, schedule.id as workScheduleId,
               schedule.work_date as workDate, change_record.change_type as changeType
        from work_assignment assignment
        join application app on app.id = assignment.application_id
        join work_schedule schedule on schedule.id = app.work_schedule_id
        join job_posting posting on posting.id = schedule.job_posting_id
        left join work_change change_record on change_record.assignment_id = assignment.id
        where posting.id = :postingId and posting.employer_id = :employerId
          and app.worker_id = :workerId and posting.title = :marker
        order by schedule.id
        """, nativeQuery = true)
    List<Row> findCases(@Param("postingId") long postingId, @Param("employerId") long employerId,
        @Param("workerId") long workerId, @Param("marker") String marker);

    interface Row {
        long getAssignmentId();
        long getWorkScheduleId();
        LocalDate getWorkDate();
        String getChangeType();
    }
}
