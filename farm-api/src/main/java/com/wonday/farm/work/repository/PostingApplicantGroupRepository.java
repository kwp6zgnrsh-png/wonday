package com.wonday.farm.work.repository;
import com.wonday.farm.application.entity.JobApplication;
import com.wonday.farm.application.repository.MyApplicationQueryRepository;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

// 한 페이지의 사람을 먼저 고른 뒤 그 사람들의 현재 회차를 모두 읽는다. 전체 연락처는 조회하지 않는다.
public interface PostingApplicantGroupRepository extends Repository<JobApplication,Long> {
 String STATE="case when app.status = 'NOT_SELECTED' and app.not_selected_reason_code = 'WORKER_WITHDRAWN' then 'WITHDRAWN' else ("+MyApplicationQueryRepository.DISPLAY_STATUS+") end";
 String FROM=" from application app join work_schedule schedule on schedule.id = app.work_schedule_id join job_posting posting on posting.id = schedule.job_posting_id left join work_assignment assignment on assignment.application_id = app.id left join work_change change_record on change_record.assignment_id = assignment.id ";
 String SCOPE=" where posting.id = :postingId and posting.employer_id = :employerId and app.is_current = 1 ";
 @Query(value="select app.worker_id as workerId, min(app.id) as anchorId "+FROM+SCOPE+" group by app.worker_id having min(app.id) > :afterId and (:filter = 'ALL' or max(case when ("+STATE+") = :filter then 1 else 0 end) = 1) order by min(app.id), app.worker_id limit :fetchLimit",nativeQuery=true)
 List<Group> groups(@Param("employerId")long employerId,@Param("postingId")long postingId,@Param("filter")String filter,@Param("afterId")long afterId,@Param("fetchLimit")int fetchLimit);
 @Query(value="select app.worker_id as workerId, worker.name as name, "+"case when "+WorkApplicantRepository.PHONE+" regexp '^[0-9]{10,11}$' then concat(left("+WorkApplicantRepository.PHONE+",3), '-',repeat('*',char_length("+WorkApplicantRepository.PHONE+")-7),'-',right("+WorkApplicantRepository.PHONE+",4)) else null end as maskedPhone, "+WorkApplicantRepository.PHONE_STATE+" as phoneState, app.id as applicationId, schedule.id as workScheduleId, coalesce(assignment.agreed_work_date,schedule.work_date) as workDate, app.application_round as applicationRound, app.status as status, app.not_selected_reason_code as notSelectedReasonCode, ("+STATE+") as workStatus "+FROM+" join member worker on worker.id = app.worker_id "+SCOPE+" and app.worker_id in (:workers) order by app.worker_id, coalesce(assignment.agreed_work_date,schedule.work_date), schedule.id, app.id",nativeQuery=true)
 List<Row> rows(@Param("employerId")long employerId,@Param("postingId")long postingId,@Param("workers")List<Long> workers);
 interface Group {long getWorkerId();long getAnchorId();}
 interface Row {long getWorkerId();String getName();String getMaskedPhone();String getPhoneState();long getApplicationId();long getWorkScheduleId();LocalDate getWorkDate();int getApplicationRound();String getStatus();String getNotSelectedReasonCode();String getWorkStatus();}
}
