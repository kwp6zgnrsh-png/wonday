package com.wonday.farm.demo.recruitmentclose;

import java.util.List;
import com.wonday.farm.work.entity.RecruitmentClosure;
import org.springframework.context.annotation.Profile;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

@Profile("farm-demo")
public interface DemoRecruitmentCloseRepository extends Repository<RecruitmentClosure, Long> {
    @Query("""
        select closureRecord from RecruitmentClosure closureRecord
        where closureRecord.employerId = :employerId and closureRecord.jobPostingId = :postingId
          and closureRecord.workScheduleId = :scheduleId
        order by closureRecord.id
        """)
    List<RecruitmentClosure> findHistory(@Param("employerId") long employerId,
        @Param("postingId") long postingId, @Param("scheduleId") long scheduleId);
}
