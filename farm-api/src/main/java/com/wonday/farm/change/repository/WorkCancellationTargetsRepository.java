package com.wonday.farm.change.repository;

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

// 사전 확인은 쓰기 없이 같은 스냅샷을 읽고, 실행은 같은 범위를 ID 순서로 잠근다.
public interface WorkCancellationTargetsRepository extends Repository<JobApplication, Long> {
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

    // 이 조회는 엔티티를 영속성 컨텍스트에 올리지 않는다. 스트림 잠금 뒤 엔티티를 새로 잠가 읽는다.
    @Query("""
        select assignment.id as assignmentId, assignment.applicationId as applicationId
        from WorkAssignment assignment where assignment.applicationId in :applicationIds order by assignment.id
        """)
    List<AssignmentReference> findAssignmentReferences(@Param("applicationIds") Collection<Long> applicationIds);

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

    interface AssignmentReference { long getAssignmentId(); long getApplicationId(); }
}
