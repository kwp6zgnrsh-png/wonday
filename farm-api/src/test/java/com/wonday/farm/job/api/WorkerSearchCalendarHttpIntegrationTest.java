package com.wonday.farm.job.api;

import static org.assertj.core.api.Assertions.assertThat;
import java.time.YearMonth;
import java.util.List;
import com.jayway.jsonpath.JsonPath;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.testsupport.ReadQueryHttpFixture;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;

@Tag("integration")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class WorkerSearchCalendarHttpIntegrationTest extends ReadQueryHttpFixture {
    private java.net.http.HttpResponse<String> search(String query)throws Exception{return ok(me.get("/api/job-postings"+query));}
    private java.net.http.HttpResponse<String> calendar(String query)throws Exception{return privateOk(me.get("/api/job-postings/calendar?month="+YearMonth.from(day)+query));}
    private List<Long> postingIds(java.net.http.HttpResponse<String> r){return numbers(r,"$.jobPostings[*].jobPostingId");}

    @Test void regionChoicesAreOrWhileDifferentFacetsAreAnd()throws Exception {
        long seoul=posting(employer,"alpha seoul","서울 종로구","11","11110",otherCrop,GROUP);schedule(seoul,day,8,17);
        long south=posting(employer,"alpha south","전남 나주시","12","12170",crop,GROUP);schedule(south,day,8,17);
        assertThat(postingIds(search("?regions=41&regions=11"))).containsExactly(seoul,posting);
        assertThat(postingIds(search("?regions=41&regions=11&cropCodes="+crop))).containsExactly(posting);
        assertThat(postingIds(search("?regions=11&cropCodes="+crop))).isEmpty();
        value(calendar("&regions=41&regions=11"),"$.postingCount",2);
        value(calendar("&regions=41&regions=11&cropCodes="+crop),"$.postingCount",1);
    }

    @Test void cropAndGroupChoicesUseOrWithinEachFacet()throws Exception {
        long other=posting(employer,"alpha second","경기도 이천시","41","41500",otherCrop,"FACILITY_HARVEST");schedule(other,day,8,17);
        assertThat(postingIds(search("?cropCodes="+crop+"&cropCodes="+otherCrop))).containsExactly(other,posting);
        assertThat(postingIds(search("?workGroupIds="+GROUP+"&workGroupIds=FACILITY_HARVEST"))).containsExactly(other,posting);
        assertThat(postingIds(search("?cropCodes="+crop+"&workGroupIds=FACILITY_HARVEST"))).isEmpty();
    }

    @Test void districtSearchRequiresCodeWhileProvinceCanIncludeLegacyAddress()throws Exception {
        long legacy=posting(employer,"legacy","경기도 이천시",null,null,crop,GROUP);schedule(legacy,day,8,17);
        assertThat(postingIds(search("?regions=41500"))).containsExactly(posting);
        assertThat(postingIds(search("?regions=41&regions=41500"))).containsExactly(legacy,posting);
        assertThat(jdbc.queryForObject("SELECT province_code FROM job_posting WHERE id=?",String.class,legacy)).isNull();
    }

    @ParameterizedTest @ValueSource(strings={"plain","alias","trim","nbsp","fullwidth","middle","lookalike","ambiguous"})
    void legacyAddressBoundaryMatchesBothListAndMonthlyAggregation(String kind)throws Exception {
        String address=switch(kind){case "plain" -> "경기도 이천시";case "alias" -> "경기 이천시";case "trim" -> "  경기도 이천시  ";case "nbsp" -> "경기도 이천시";case "fullwidth" -> "경기도　이천시";case "middle" -> "작업지 경기도 이천시";case "lookalike" -> "경기도로 농장";case "ambiguous" -> "광주 농장";default -> throw new AssertionError(kind);};
        long legacy=posting(employer,"legacy",address,null,null,crop,GROUP);schedule(legacy,day,8,17);
        boolean included=List.of("plain","alias","trim").contains(kind);
        var ids=postingIds(search("?regions=41"));if(included)assertThat(ids).containsExactly(legacy,posting);else assertThat(ids).containsExactly(posting);
        value(calendar("&regions=41"),"$.postingCount",included?2:1);
        assertThat(jdbc.queryForObject("SELECT district_code FROM job_posting WHERE id=?",String.class,legacy)).isNull();
    }

    @Test void explicitRegionCodeWinsOverConflictingAddressInListAndCalendar()throws Exception {
        jdbc.update("UPDATE job_posting SET province_code='11',district_code='11110' WHERE id=?",posting);
        assertThat(postingIds(search("?regions=41"))).isEmpty();assertThat(postingIds(search("?regions=11"))).containsExactly(posting);
        value(calendar("&regions=41"),"$.postingCount",0);value(calendar("&regions=11"),"$.postingCount",1);
    }

    @Test void districtParentIncludesCatalogChildrenWithoutAddressGuessing()throws Exception {
        var parent=com.wonday.farm.reference.SearchRegionCatalog.districts().stream().filter(d->d.code().equals("41110")).findFirst().orElseThrow();
        var child=com.wonday.farm.reference.SearchRegionCatalog.districts().stream().filter(d->d.provinceCode().equals(parent.provinceCode())&&d.name().startsWith(parent.name()+" ")).findFirst().orElseThrow();
        long p=posting(employer,"child","경기도 수원시",child.provinceCode(),child.code(),crop,GROUP);schedule(p,day,8,17);
        assertThat(postingIds(search("?regions="+parent.code()))).containsExactly(p);
    }

    @Test void keywordsAreNormalizedDeduplicatedAndAllMustMatchAcrossFields()throws Exception {
        String q=encode("  ALPHA   fresh ALPHA ");assertThat(postingIds(search("?q="+q))).containsExactly(posting);
        assertThat(postingIds(search("?q="+encode("alpha missing")))).isEmpty();
        assertThat(postingIds(search("?q="+encode("alpha%")))).isEmpty();
        assertThat(postingIds(search("?q="+encode("alpha_")))).isEmpty();
    }

    @Test void selectedDateAndTimeMustMatchTheSameSchedule()throws Exception {
        jdbc.update("UPDATE work_schedule SET planned_start_at=?,planned_end_at=? WHERE id=?",day.plusDays(1).atTime(9,0),day.plusDays(1).atTime(18,0),second);
        assertThat(postingIds(search("?dates="+day+"&startTime=09:00&endTime=18:00"))).isEmpty();
        var r=search("?dates="+day+"&dates="+day.plusDays(1)+"&startTime=09:00&endTime=18:00");assertThat(postingIds(r)).containsExactly(posting);assertThat(JsonPath.<List<String>>read(r.body(),"$.jobPostings[0].recruitingWorkDates")).containsExactly(day.plusDays(1).toString());
        assertThat(postingIds(search("?dates="+day+"&startTime=08:00&endTime=17:00"))).containsExactly(posting);
    }

    @Test void overnightEndIsNotMistakenForEndOnSelectedDay()throws Exception {
        jdbc.update("UPDATE work_schedule SET planned_start_at=?,planned_end_at=? WHERE id=?",day.atTime(22,0),day.plusDays(1).atTime(6,0),first);
        assertThat(postingIds(search("?dates="+day+"&endTime=23:59"))).isEmpty();
        assertThat(postingIds(search("?dates="+day))).containsExactly(posting);
    }

    @Test void searchSummaryContainsOnlyMatchingDatesButDetailContainsAllStates()throws Exception {
        jdbc.update("UPDATE work_schedule SET status='PAUSED' WHERE id=?",second);
        var r=search("?dates="+day);assertThat(JsonPath.<List<String>>read(r.body(),"$.jobPostings[0].recruitingWorkDates")).containsExactly(day.toString());
        var detail=ok(me.get("/api/job-postings/"+posting));assertThat(numbers(detail,"$.schedules[*].workScheduleId")).containsExactly(first,second);value(detail,"$.schedules[1].unavailableReason","RECRUITMENT_PAUSED");
    }

    @Test void pagesCountOnlyMatchingPostingsAfterFilteringAndUseDescendingIds()throws Exception {
        long b=posting(employer,"alpha b","경기도 이천시","41","41500",crop,GROUP);schedule(b,day,8,17);
        long c=posting(employer,"alpha c","경기도 이천시","41","41500",crop,GROUP);schedule(c,day,8,17);
        long hidden=posting(employer,"alpha hidden","경기도 이천시","41","41500",crop,GROUP);long s=schedule(hidden,day,8,17);jdbc.update("UPDATE work_schedule SET status='PAUSED' WHERE id=?",s);
        var page=search("?regions=41&page=0&size=2");assertThat(postingIds(page)).containsExactly(c,b);value(page,"$.hasNext",true);
        var last=search("?regions=41&page=1&size=2");assertThat(postingIds(last)).containsExactly(posting);value(last,"$.hasNext",false);
        assertThat(postingIds(search("?regions=41&page=2&size=2"))).isEmpty();
        var exact=search("?regions=41&page=0&size=3");value(exact,"$.hasNext",false);
    }

    @Test void listAndCalendarContinueBeyondOneHundredRejectedCandidates()throws Exception {
        // DB 후보 조회에는 들어오되 최종 시간대 판정에서 제외되는 신규 공고를 101개 만든다.
        for(int i=0;i<101;i++){long p=posting(employer,"alpha invalid "+i,"경기도 이천시","41","41500",crop,GROUP);schedule(p,day,8,17);jdbc.update("UPDATE job_posting SET time_zone='Invalid/Zone' WHERE id=?",p);}
        assertThat(postingIds(search("?size=1"))).containsExactly(posting);
        assertThat(postingIds(search("?q=alpha&size=1"))).containsExactly(posting);
        value(calendar("&regions=41"),"$.postingCount",1);
    }

    @ParameterizedTest @ValueSource(strings={"PAUSED","CLOSED","REMOVED"})
    void nonOpenSchedulesAreExcludedFromListAndMonthButStillInDetail(String state)throws Exception {
        jdbc.update("UPDATE work_schedule SET status=? WHERE id IN (?,?)",state,first,second);
        assertThat(postingIds(search(""))).isEmpty();value(calendar(""),"$.postingCount",0);
        var detail=ok(me.get("/api/job-postings/"+posting));assertThat(numbers(detail,"$.schedules[*].workScheduleId")).containsExactly(first,second);
    }

    @ParameterizedTest @ValueSource(strings={"started","missingZone","invalidZone"})
    void unavailableStartOrTimezoneCannotBecomeRecruitingResults(String kind)throws Exception {
        if(kind.equals("started"))jdbc.update("UPDATE work_schedule SET planned_start_at=?,planned_end_at=? WHERE job_posting_id=?",day.minusYears(2).atTime(8,0),day.minusYears(2).atTime(17,0),posting);
        else jdbc.update("UPDATE job_posting SET time_zone=? WHERE id=?",kind.equals("missingZone")?"":"Invalid/Zone",posting);
        assertThat(postingIds(search("?regions=41"))).isEmpty();value(calendar(""),"$.postingCount",0);
        String reason=kind.equals("started")?"SCHEDULE_STARTED":"TIME_ZONE_UNAVAILABLE";value(ok(me.get("/api/job-postings/"+posting)),"$.schedules[0].unavailableReason",reason);
    }

    @Test void fullCapacityDoesNotRemovePublicPostingButLocksApplication()throws Exception {
        long a=apply(me,posting,first);select(posting,first,a);var other=login(account(MemberRole.WORKER));long b=apply(other,posting,first);select(posting,first,b);
        var r=search("?dates="+day);assertThat(postingIds(r)).containsExactly(posting);value(r,"$.jobPostings[0].recruitingSchedules[0].remainingSlots",0);value(r,"$.jobPostings[0].recruitingSchedules[0].unavailableReason","CAPACITY_FULL");
        value(calendar(""),"$.postingCount",1);
    }

    @Test void memberSpecificReasonsDoNotLeakToAnotherWorkersDetail()throws Exception {
        long app=apply(me,posting,first);value(ok(me.get("/api/job-postings/"+posting)),"$.schedules[0].unavailableReason","ALREADY_APPLIED");
        select(posting,first,app);value(ok(me.get("/api/job-postings/"+posting)),"$.schedules[0].unavailableReason","ALREADY_CONFIRMED");
        var other=login(account(MemberRole.WORKER));var r=ok(other.get("/api/job-postings/"+posting));value(r,"$.schedules[0].unavailableReason",null);value(r,"$.schedules[0].canApply",true);
    }

    @Test void cancellationRestoresSlotsAndAllowsOriginalWorkerToReapplyInDetail()throws Exception {
        long app=apply(me,posting,first),assignment=select(posting,first,app);cancel(assignment);
        var r=ok(me.get("/api/job-postings/"+posting));value(r,"$.schedules[0].confirmedCount",0);value(r,"$.schedules[0].remainingSlots",2);value(r,"$.schedules[0].canApply",true);value(r,"$.schedules[0].unavailableReason",null);
    }

    @Test void monthlyCountsAreDistinctPostingsPerDayAndAcrossMonth()throws Exception {
        long b=posting(employer,"second","경기도 이천시","41","41500",crop,GROUP);schedule(b,day,8,17);
        var r=calendar("");value(r,"$.postingCount",2);value(r,"$.days[0].postingCount",2);value(r,"$.days[1].postingCount",1);value(r,"$.days[2].postingCount",0);
        assertThat(JsonPath.<List<?>>read(r.body(),"$.days")).hasSize(YearMonth.from(day).lengthOfMonth());
    }

    @Test void monthBoundariesExcludeAdjacentMonthsAndIgnoreUnrelatedQueryFields()throws Exception {
        schedule(posting,day.minusDays(1),8,17);schedule(posting,YearMonth.from(day).plusMonths(1).atDay(1),8,17);
        var r=calendar("&dates="+day.plusDays(20)+"&startTime=23:00&endTime=23:30&q=missing");
        value(r,"$.postingCount",1);value(r,"$.days[0].postingCount",1);value(r,"$.days[1].postingCount",1);
        assertThat(JsonPath.<List<String>>read(r.body(),"$.days[*].workDate")).doesNotContain(day.minusDays(1).toString(),YearMonth.from(day).plusMonths(1).atDay(1).toString());
    }

    @ParameterizedTest @ValueSource(strings={"page=-1","size=0","size=101"})
    void invalidPaginationIsRejected(String query)throws Exception {error(me.get("/api/job-postings?"+query),400,"INVALID_PAGINATION");}

    @ParameterizedTest @ValueSource(strings={"regions=99","cropCodes=UNKNOWN999999","workGroupIds=BOGUS","dates=2030-02-30","startTime=25:00","startTime=18:00&endTime=08:00"})
    void invalidSearchConditionsDoNotBecomeUnfilteredResults(String query)throws Exception {error(me.get("/api/job-postings?"+query),400,"INVALID_SEARCH");}

    @ParameterizedTest @ValueSource(strings={"0000-01","2030-13","2030-1","bad"})
    void invalidMonthIsRejected(String month)throws Exception {error(me.get("/api/job-postings/calendar?month="+month),400,"INVALID_SEARCH");}

    @Test void optionsReturnCatalogCodesAndProtectEmployerOnlyRegistrationOptions()throws Exception {
        var workerOptions=privateOk(me.get("/api/job-search/options"));assertThat(JsonPath.<List<String>>read(workerOptions.body(),"$.crops[*].code")).contains(crop);assertThat(JsonPath.<List<String>>read(workerOptions.body(),"$.districts[*].code")).contains("41500");
        privateOk(owner.get("/api/job-search/options"));var registration=privateOk(owner.get("/api/job-postings/options"));assertThat(JsonPath.<List<String>>read(registration.body(),"$.crops[*].code")).contains(crop);assertThat(me.get("/api/job-postings/options").statusCode()).isEqualTo(403);
    }

    @Test void workerReadPermissionsAndMissingPostingAreEnforced()throws Exception {
        for(String path:List.of("/api/job-postings","/api/job-postings/"+posting,"/api/job-postings/calendar?month="+YearMonth.from(day))){assertThat(owner.get(path).statusCode()).isEqualTo(403);assertThat(anonymous().get(path).statusCode()).isEqualTo(401);}
        error(me.get("/api/job-postings/999999999"),404,"JOB_POSTING_NOT_FOUND");
        assertThat(anonymous().get("/api/job-search/options").statusCode()).isEqualTo(401);
    }

    @Test void listDetailCalendarAndOptionsDoNotChangeBusinessData()throws Exception {
        var before=snapshot();search("?regions=41");ok(me.get("/api/job-postings/"+posting));calendar("");privateOk(me.get("/api/job-search/options"));privateOk(owner.get("/api/job-postings/options"));assertThat(snapshot()).isEqualTo(before);
    }
}
