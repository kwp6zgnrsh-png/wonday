package com.wonday.farm.work.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.change.entity.WorkChange;
import com.wonday.farm.job.entity.WorkSchedule;
import com.wonday.farm.work.entity.WorkAssignment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

// 사전 확인은 같은 읽기 스냅샷을 사용하고, 마감은 현재 회차만 ID 순서로 잠근다.
public interface RecruitmentCloseTargetsRepository extends Repository<JobApplication, Long> {
    @Query("""
        select schedule from WorkSchedule schedule join fetch schedule.jobPosting posting
        where schedule.id = :scheduleId and posting.id = :postingId and posting.employer.id = :employerId
        """)
    Optional<WorkSchedule> findOwnedSchedule(@Param("employerId") long employerId,
        @Param("postingId") long postingId, @Param("scheduleId") long scheduleId);

    @Query("select app from JobApplication app where app.workScheduleId = :scheduleId and app.current = true order by app.id")
    List<JobApplication> findCurrent(@Param("scheduleId") long scheduleId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select app from JobApplication app where app.workScheduleId = :scheduleId and app.current = true order by app.id")
    List<JobApplication> findCurrentForUpdate(@Param("scheduleId") long scheduleId);

    @Query("select assignment from WorkAssignment assignment where assignment.applicationId in :applicationIds order by assignment.id")
    List<WorkAssignment> findAssignments(@Param("applicationIds") Collection<Long> applicationIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select assignment from WorkAssignment assignment where assignment.applicationId in :applicationIds order by assignment.id")
    List<WorkAssignment> findAssignmentsForUpdate(@Param("applicationIds") Collection<Long> applicationIds);

    @Query("select change from WorkChange change where change.assignmentId in :assignmentIds order by change.assignmentId")
    List<WorkChange> findChanges(@Param("assignmentIds") Collection<Long> assignmentIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select change from WorkChange change where change.assignmentId in :assignmentIds order by change.assignmentId")
    List<WorkChange> findChangesForUpdate(@Param("assignmentIds") Collection<Long> assignmentIds);
}
