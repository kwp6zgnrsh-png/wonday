package com.wonday.farm.work.repository;
import static org.assertj.core.api.Assertions.assertThat;
import com.wonday.farm.application.repository.MyApplicationQueryRepository;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.data.jpa.repository.Query;
// 검증자 작성(2026-12-04). 쿼리 문자열만 대조한다. SQL을 실행하지 않는다.
class PostingApplicantGroupRepositoryDeclarationTest{
 static String sql(String name){return Arrays.stream(PostingApplicantGroupRepository.class.getMethods()).filter(m->m.getName().equals(name)).findFirst().orElseThrow().getAnnotation(Query.class).value().replaceAll("\\s+"," ");}
 @Test void bothQueriesScopeOwnerPostingAndCurrentRound(){for(String n:List.of("groups","rows"))assertThat(sql(n)).contains("posting.id = :postingId and posting.employer_id = :employerId and app.is_current = 1");}
 @Test void groupQueryHasOneRowPerWorkerWithPagingOutsideStatus(){assertThat(sql("groups")).contains("group by app.worker_id having min(first_entry.first_application_id) > :afterId and (:filter = 'ALL' or max(case when (").contains(") = :filter then 1 else 0 end) = 1) order by min(first_entry.first_application_id), app.worker_id limit :fetchLimit").doesNotContain("offset");}
 @Test void anchorIncludesHistoricalRoundsOfSamePostingAndWorker(){
  assertThat(PostingApplicantGroupRepository.HISTORY).contains("min(history.id) as first_application_id", "group by history.worker_id, history_schedule.job_posting_id", "first_entry.worker_id = app.worker_id", "first_entry.job_posting_id = posting.id").doesNotContain("is_current");
  assertThat(sql("groups")).contains("app.is_current = 1", "min(first_entry.first_application_id) as anchorId");
 }
 @Test void rowsReturnEveryCurrentDateNotOnlyFilteredOnes(){assertThat(sql("rows")).contains("app.worker_id in (:workers)").doesNotContain(":filter").endsWith("order by app.worker_id, coalesce(assignment.agreed_work_date,schedule.work_date), schedule.id, app.id").contains("coalesce(assignment.agreed_work_date,schedule.work_date) as workDate");}
 @Test void withdrawnNeedsBothStatusAndReasonAndReusesTheExistingDisplayStatus(){
  var state=PostingApplicantGroupRepository.STATE.replaceAll("\\s+"," ");assertThat(state).startsWith("case when app.status = 'NOT_SELECTED' and app.not_selected_reason_code = 'WORKER_WITHDRAWN' then 'WITHDRAWN' else (").contains(MyApplicationQueryRepository.DISPLAY_STATUS.replaceAll("\\s+"," ").trim());
 }
 @Test void listNeverSelectsFullPhoneResumeOrOtherPersonalColumns(){
  var s=sql("rows");assertThat(s).contains("end as maskedPhone").contains("end as phoneState").doesNotContain("worker.phone as").doesNotContain("resume").doesNotContain("resident").doesNotContain("login_id").doesNotContain("account");
  assertThat(Arrays.stream(PostingApplicantGroupRepository.Row.class.getMethods()).map(m->m.getName())).doesNotContain("getPhone");
 }
 @Test void queriesOnlyRead(){for(String n:List.of("groups","rows"))assertThat(sql(n)).startsWith("select ").doesNotContainIgnoringCase(" for update").doesNotContainIgnoringCase("insert ").doesNotContainIgnoringCase("delete ");}
}
