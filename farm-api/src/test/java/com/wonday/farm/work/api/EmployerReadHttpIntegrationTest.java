package com.wonday.farm.work.api;

import static org.assertj.core.api.Assertions.assertThat;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import com.jayway.jsonpath.JsonPath;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.testsupport.ReadQueryHttpFixture;
import com.wonday.farm.work.validation.WorkApplicantCursor;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;

@Tag("integration")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class EmployerReadHttpIntegrationTest extends ReadQueryHttpFixture {
    @Test void emptyOwnerAndApplicantResponsesHaveZeroCountsAndNoCursor()throws Exception {
        var other=login(account(MemberRole.EMPLOYER));var mine=privateOk(other.get("/api/job-postings/mine"));
        assertThat(numbers(mine,"$.jobPostings[*].jobPostingId")).isEmpty();value(mine,"$.summary.postingCount",0);
        var date=privateOk(owner.get(applicants(first)));assertThat(numbers(date,"$.items[*].applicationId")).isEmpty();value(date,"$.confirmedCount",0);value(date,"$.remainingSlots",2);value(date,"$.hasMore",false);value(date,"$.nextCursor",null);
        var group=privateOk(owner.get(groups()));assertThat(numbers(group,"$.items[*].workerId")).isEmpty();value(group,"$.hasMore",false);value(group,"$.nextCursor",null);
    }

    @Test void mineReturnsOnlySessionOwnersPostingsInDescendingIdOrder()throws Exception {
        long later=posting(employer,"later","서울 종로구","11","11110",crop,GROUP);
        var foreign=account(MemberRole.EMPLOYER);posting(foreign,"foreign","서울 종로구","11","11110",crop,GROUP);
        var r=privateOk(owner.get("/api/job-postings/mine?employerId="+foreign.getId()));
        assertThat(numbers(r,"$.jobPostings[*].jobPostingId")).containsExactly(later,posting);value(r,"$.summary.postingCount",2);
        assertThat(JsonPath.<Object>read(r.body(),"$.asOf")).isNotNull();
    }

    @Test void mineDeduplicatesWorkersAcrossDatesButCountsDateApplicationsSeparately()throws Exception {
        apply(me,posting,first);apply(me,posting,second);var other=login(account(MemberRole.WORKER));apply(other,posting,first);
        var r=privateOk(owner.get("/api/job-postings/mine"));
        value(r,"$.summary.applicantCount",2);value(r,"$.summary.pendingCount",2);
        value(r,"$.jobPostings[0].applicantCount",2);value(r,"$.jobPostings[0].pendingCount",2);
        assertThat(numbers(r,"$.jobPostings[0].schedules[*].applicantCount")).containsExactly(2L,1L);
        value(r,"$.summary.recruitingPostingCount",1);
    }

    @Test void mineAndDateListsDoNotCountReapplicationRoundsAsMorePeople()throws Exception {
        long old=apply(me,posting,first);withdraw(me,old);long current=apply(me,posting,first);
        var mine=privateOk(owner.get("/api/job-postings/mine"));value(mine,"$.summary.applicantCount",1);value(mine,"$.summary.pendingCount",1);value(mine,"$.jobPostings[0].schedules[0].applicantCount",1);
        var date=privateOk(owner.get(applicants(first)+"?status=ALL"));assertThat(numbers(date,"$.items[*].applicationId")).containsExactly(current);
        error(owner.get(applicants(first)+"/"+old),404,"APPLICATION_NOT_FOUND");
    }

    @Test void cancellationReleasesOccupiedSlotsWithoutErasingApplicantHistory()throws Exception {
        long app=apply(me,posting,first),assignment=select(posting,first,app);
        var before=privateOk(owner.get(applicants(first)+"?status=ALL"));value(before,"$.confirmedCount",1);value(before,"$.remainingSlots",1);
        cancel(assignment);var after=privateOk(owner.get(applicants(first)+"?status=ALL"));value(after,"$.confirmedCount",0);value(after,"$.remainingSlots",2);
        value(after,"$.items[0].workStatus","CANCELLED");value(privateOk(owner.get("/api/job-postings/mine")),"$.summary.applicantCount",1);
    }

    @ParameterizedTest @ValueSource(strings={"OPEN","PAUSED","CLOSED","REMOVED"})
    void ownedScheduleStatesRemainReadableAndRecruitingFlagMatchesState(String state)throws Exception {
        apply(me,posting,first);jdbc.update("UPDATE work_schedule SET status=? WHERE id IN (?,?)",state,first,second);
        var mine=privateOk(owner.get("/api/job-postings/mine"));value(mine,"$.jobPostings[0].recruiting",state.equals("OPEN"));value(mine,"$.jobPostings[0].schedules[0].status",state);
        value(privateOk(owner.get(applicants(first)+"?status=ALL")),"$.recruitmentStatus",state);
    }

    @Test void defaultDateFilterIsPendingAndSelectedFilterUsesApplicationStatus()throws Exception {
        long selected=apply(me,posting,first);select(posting,first,selected);var c=login(account(MemberRole.WORKER));long pending=apply(c,posting,first);
        assertThat(numbers(privateOk(owner.get(applicants(first))),"$.items[*].applicationId")).containsExactly(pending);
        var r=privateOk(owner.get(applicants(first)+"?status=SELECTED"));assertThat(numbers(r,"$.items[*].applicationId")).containsExactly(selected);value(r,"$.items[0].workStatus","CONFIRMED");
    }

    @Test void withdrawnDateFilterExcludesOrdinaryRecruitmentClosedApplications()throws Exception {
        long withdrawn=apply(me,posting,first);withdraw(me,withdrawn);var c=login(account(MemberRole.WORKER));long ordinary=apply(c,posting,first);closeRecruitment(first);
        var r=privateOk(owner.get(applicants(first)+"?status=WITHDRAWN"));assertThat(numbers(r,"$.items[*].applicationId")).containsExactly(withdrawn);value(r,"$.items[0].status","NOT_SELECTED");value(r,"$.items[0].notSelectedReasonCode","WORKER_WITHDRAWN");value(r,"$.items[0].canViewContact",false);
        assertThat(numbers(privateOk(owner.get(applicants(first)+"?status=NOT_SELECTED")),"$.items[*].applicationId")).containsExactly(ordinary);
    }

    @Test void datePaginationUsesAscendingTimestampThenIdAndEndsWithoutCursor()throws Exception {
        long a=apply(me,posting,first),b=apply(login(account(MemberRole.WORKER)),posting,first),c=apply(login(account(MemberRole.WORKER)),posting,first);
        jdbc.update("UPDATE application SET applied_at_utc=? WHERE work_schedule_id=?",LocalDateTime.now(ZoneOffset.UTC).minusDays(1),first);
        var page=privateOk(owner.get(applicants(first)+"?limit=2"));assertThat(numbers(page,"$.items[*].applicationId")).containsExactly(a,b);value(page,"$.hasMore",true);
        var last=privateOk(owner.get(applicants(first)+"?limit=2&cursor="+cursor(page)));assertThat(numbers(last,"$.items[*].applicationId")).containsExactly(c);value(last,"$.hasMore",false);value(last,"$.nextCursor",null);
    }

    @Test void dateCursorKeepsBoundaryWhenAnchorBecomesPastRound()throws Exception {
        long anchor=apply(me,posting,first),b=apply(login(account(MemberRole.WORKER)),posting,first);
        jdbc.update("UPDATE application SET applied_at_utc=? WHERE id=?",LocalDateTime.now(ZoneOffset.UTC).minusDays(2),anchor);
        jdbc.update("UPDATE application SET applied_at_utc=? WHERE id=?",LocalDateTime.now(ZoneOffset.UTC).minusDays(1),b);
        var page=privateOk(owner.get(applicants(first)+"?limit=1"));withdraw(me,anchor);long replacement=apply(me,posting,first);
        assertThat(numbers(privateOk(owner.get(applicants(first)+"?limit=20&cursor="+cursor(page))),"$.items[*].applicationId")).containsExactly(b,replacement);
    }

    @ParameterizedTest @ValueSource(strings={"filter","schedule","owner","missingAnchor"})
    void dateCursorCannotCrossScopeOrInventAnchor(String kind)throws Exception {
        apply(me,posting,first);apply(login(account(MemberRole.WORKER)),posting,first);
        String token=cursor(privateOk(owner.get(applicants(first)+"?limit=1"))),path=applicants(first)+"?cursor="+token;
        switch(kind){case "filter" -> path+="&status=ALL";case "schedule" -> path=applicants(second)+"?cursor="+token;case "owner" -> path=applicants(first)+"?cursor="+WorkApplicantCursor.encode(employer.getId()+999999,posting,first,"PENDING",1);case "missingAnchor" -> path=applicants(first)+"?cursor="+WorkApplicantCursor.encode(employer.getId(),posting,first,"PENDING",999999999);default -> throw new AssertionError(kind);}
        error(owner.get(path),400,"INVALID_CURSOR");
    }

    @ParameterizedTest @ValueSource(strings={"status=BOGUS","limit=0","limit=101","limit=x","limit=1&limit=2","status=ALL&status=PENDING"})
    void dateAndGroupListsRejectInvalidFiltersAndPageSizes(String query)throws Exception {
        error(owner.get(applicants(first)+"?"+query),400,"INVALID_REQUEST");error(owner.get(groups()+"?"+query),400,"INVALID_REQUEST");
    }

    @Test void listAndDetailMaskPhoneWhileDedicatedContactReadsLatestNumber()throws Exception {
        long app=apply(me,posting,first);var list=privateOk(owner.get(applicants(first)));var detail=privateOk(owner.get(applicants(first)+"/"+app));
        value(list,"$.items[0].maskedPhone","010-****-5678");value(detail,"$.maskedPhone","010-****-5678");assertThat(list.body()).doesNotContain("010-1234-5678","01012345678");assertThat(detail.body()).doesNotContain("010-1234-5678","01012345678");
        jdbc.update("UPDATE member SET phone='010-9876-5432' WHERE id=?",worker.getId());value(privateOk(owner.get(applicants(first)+"/"+app+"/contact")),"$.phone","01098765432");
    }

    @Test void contactIsDeniedAfterWithdrawalAndForPastRoundAfterReapplication()throws Exception {
        long app=apply(me,posting,first);withdraw(me,app);error(owner.get(applicants(first)+"/"+app+"/contact"),403,"CONTACT_ACCESS_DENIED");apply(me,posting,first);error(owner.get(applicants(first)+"/"+app+"/contact"),403,"CONTACT_ACCESS_DENIED");
    }

    @Test void applicantDetailPreservesOriginalConditionsAndLatestComparison()throws Exception {
        long app=apply(me,posting,first);changeSchedule(first,day.plusDays(3));var r=privateOk(owner.get(applicants(first)+"/"+app));
        value(r,"$.appliedTermsVersion",1);value(r,"$.latestTermsVersion",2);value(r,"$.conditionComparisonStatus","CHANGED");value(r,"$.appliedConditions.workDate",day.toString());value(r,"$.latestConditions.workDate",day.plusDays(3).toString());
        assertThat(JsonPath.<List<String>>read(r.body(),"$.changedFields")).contains("workDate","plannedStartAt");value(r,"$.appliedConditions.latitude",null);value(r,"$.comparisonComplete",false);
    }

    @Test void groupReturnsOnePersonWithAllCurrentDatesAndLinksToDateDetail()throws Exception {
        long a=apply(me,posting,first),b=apply(me,posting,second);var r=privateOk(owner.get(groups()));assertThat(numbers(r,"$.items[*].workerId")).containsExactly(worker.getId());
        assertThat(numbers(r,"$.items[0].dates[*].applicationId")).containsExactly(a,b);value(r,"$.items[0].maskedPhone","010-****-5678");assertThat(r.body()).doesNotContain("010-1234-5678","01012345678");value(privateOk(owner.get(applicants(second)+"/"+b)),"$.workerId",worker.getId());
    }

    @Test void groupFilterSelectsPeopleButKeepsTheirOtherCurrentDates()throws Exception {
        long withdrawn=apply(me,posting,first);withdraw(me,withdrawn);long pending=apply(me,posting,second);
        var c=login(account(MemberRole.WORKER));apply(c,posting,second);
        var r=privateOk(owner.get(groups()+"?status=WITHDRAWN"));assertThat(numbers(r,"$.items[*].workerId")).containsExactly(worker.getId());assertThat(numbers(r,"$.items[0].dates[*].applicationId")).containsExactly(withdrawn,pending);value(r,"$.items[0].dates[0].workStatus","WITHDRAWN");
        assertThat(numbers(privateOk(owner.get(groups()+"?status=NOT_SELECTED")),"$.items[*].workerId")).isEmpty();
    }

    @Test void groupPagesNeverRepeatAlreadySeenPersonAfterReapplication()throws Exception {
        long original=apply(me,posting,first);var secondWorker=account(MemberRole.WORKER);apply(login(secondWorker),posting,first);var thirdWorker=account(MemberRole.WORKER);apply(login(thirdWorker),posting,first);
        var page=privateOk(owner.get(groups()+"?limit=1"));assertThat(numbers(page,"$.items[*].workerId")).containsExactly(worker.getId());
        withdraw(me,original);long replacement=apply(me,posting,first);
        var next=privateOk(owner.get(groups()+"?limit=1&cursor="+cursor(page)));assertThat(numbers(next,"$.items[*].workerId")).containsExactly(secondWorker.getId());
        var last=privateOk(owner.get(groups()+"?limit=1&cursor="+cursor(next)));assertThat(numbers(last,"$.items[*].workerId")).containsExactly(thirdWorker.getId());value(last,"$.hasMore",false);value(last,"$.nextCursor",null);
        var restart=privateOk(owner.get(groups()+"?limit=1"));assertThat(numbers(restart,"$.items[0].dates[*].applicationId")).containsExactly(replacement);value(restart,"$.items[0].dates[0].applicationRound",2);
    }

    @Test void groupAndDateCursorsAreNotInterchangeableAndUnknownParametersAreRejected()throws Exception {
        apply(me,posting,first);apply(login(account(MemberRole.WORKER)),posting,first);
        var dates=privateOk(owner.get(applicants(first)+"?limit=1"));var people=privateOk(owner.get(groups()+"?limit=1"));
        error(owner.get(groups()+"?status=PENDING&cursor="+cursor(dates)),400,"INVALID_CURSOR");error(owner.get(applicants(first)+"?status=ALL&cursor="+cursor(people)),400,"INVALID_CURSOR");error(owner.get(groups()+"?unexpected=1"),400,"INVALID_REQUEST");
    }

    @Test void ownerScopeAndRolesProtectListsDetailsGroupsAndContact()throws Exception {
        long app=apply(me,posting,first);var other=login(account(MemberRole.EMPLOYER));
        for(String path:List.of(applicants(first),applicants(first)+"/"+app,applicants(first)+"/"+app+"/contact",groups())){
            error(other.get(path),404,"JOB_POSTING_NOT_FOUND");assertThat(me.get(path).statusCode()).isEqualTo(403);assertThat(anonymous().get(path).statusCode()).isEqualTo(401);
        }
        error(owner.get(applicants(second)+"/"+app),404,"APPLICATION_NOT_FOUND");
        assertThat(me.get("/api/job-postings/mine").statusCode()).isEqualTo(403);assertThat(anonymous().get("/api/job-postings/mine").statusCode()).isEqualTo(401);
    }

    @Test void readEndpointsDoNotMutateBusinessRowsAndExactPageHasNoNext()throws Exception {
        long app=apply(me,posting,first);var before=snapshot();
        for(String path:List.of("/api/job-postings/mine",applicants(first)+"?limit=1",applicants(first)+"/"+app,applicants(first)+"/"+app+"/contact",groups()+"?limit=1"))privateOk(owner.get(path));
        var date=privateOk(owner.get(applicants(first)+"?limit=1"));value(date,"$.hasMore",false);value(date,"$.nextCursor",null);var group=privateOk(owner.get(groups()+"?limit=1"));value(group,"$.hasMore",false);value(group,"$.nextCursor",null);assertThat(snapshot()).isEqualTo(before);
    }
}
