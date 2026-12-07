package com.wonday.farm.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static com.wonday.farm.job.testsupport.JobPostingRequests.json;

import java.net.URLEncoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.jayway.jsonpath.JsonPath;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.reference.AgriculturalCodeCatalog;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

// 조회 묶음 전용 fixture다. 기존 격리 설정·리스너·컨테이너 수명을 변경하지 않는다.
// 지원·철회·선정·취소·마감은 HTTP, 기초 자료와 과거/비정상 자료는 명시적 JDBC fixture다.
public abstract class ReadQueryHttpFixture extends FarmIntegrationTestSupport {
    private static final String PASSWORD="read-query-integration-only";
    protected static final String GROUP="OPEN_FIELD_HARVEST";
    @LocalServerPort protected int port;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected MemberRepository members;
    @Autowired protected PasswordEncoder encoder;
    @Autowired protected AgriculturalCodeCatalog catalog;
    protected Member employer,worker;
    protected FarmAuthClient owner,me;
    protected long posting,first,second;
    protected LocalDate day;
    protected String crop,otherCrop;
    private final List<FarmAuthClient> clients=new ArrayList<>();

    @BeforeEach protected void queryFixtures() throws Exception {
        employer=account(MemberRole.EMPLOYER);worker=account(MemberRole.WORKER);
        crop=catalog.cropOptions().get(0).code();otherCrop=catalog.cropOptions().get(1).code();
        day=YearMonth.from(LocalDate.now(ZoneOffset.UTC)).plusMonths(2).atDay(1);
        posting=posting(employer,"alpha harvest","경기도 이천시 가상 작업지","41","41500",crop,GROUP);
        first=schedule(posting,day,8,17);second=schedule(posting,day.plusDays(1),8,17);
        owner=login(employer);me=login(worker);
    }
    @AfterEach protected void releaseQueryClients(){clients.forEach(FarmAuthClient::close);}
    protected Member account(MemberRole role){return members.saveAndFlush(new Member("read-it-"+UUID.randomUUID(),encoder.encode(PASSWORD),"조회 통합 계정","010-1234-5678",role));}
    protected FarmAuthClient anonymous(){var client=new FarmAuthClient(port);clients.add(client);return client;}
    protected FarmAuthClient login(Member member)throws Exception {var c=anonymous();assertThat(c.login(member.getLoginId(),PASSWORD,c.csrf()).statusCode()).isEqualTo(204);return c;}
    protected long posting(Member employer,String title,String address,String province,String district,String crop,String group){
        return insert("INSERT INTO job_posting (employer_id,title,description,crop_code,work_location,default_headcount,default_daily_wage,time_zone,work_group_id,latitude,longitude,province_code,district_code) VALUES (?,?,'fresh apple work',?,?,2,120000,'Asia/Seoul',?,37.123456,127.123456,?,?)",employer.getId(),title,crop,address,group,province,district);
    }
    protected long schedule(long p,LocalDate date,int start,int end){return insert("INSERT INTO work_schedule (job_posting_id,work_date,planned_start_at,planned_end_at,status,terms_version) VALUES (?,?,?,?,'OPEN',1)",p,date,date.atTime(start,0),date.atTime(end,0));}
    protected String schedulePath(long p,long s){return "/api/job-postings/"+p+"/schedules/"+s;}
    protected String applicants(long s){return schedulePath(posting,s)+"/applications";}
    protected String groups(){return "/api/job-postings/"+posting+"/applicant-groups";}
    protected long apply(FarmAuthClient client,long p,long s)throws Exception {
        var r=client.post("/api/job-postings/"+p+"/applications","application/json",json(Map.of("schedules",List.of(Map.of("workScheduleId",s,"termsVersion",1)))),client.csrf(),Map.of("Idempotency-Key",UUID.randomUUID().toString()));
        assertThat(r.statusCode()).as(r.body()).isEqualTo(201);return number(r,"$.applications[0].applicationId");
    }
    protected void withdraw(FarmAuthClient client,long app)throws Exception{var r=client.post("/api/me/applications/"+app+"/withdrawal","application/json","",client.csrf());assertThat(r.statusCode()).as(r.body()).isEqualTo(200);}
    protected long select(long p,long s,long app)throws Exception {var r=owner.post(schedulePath(p,s)+"/applications/"+app+"/selection","application/json",json(Map.of("termsVersion",1)),owner.csrf());assertThat(r.statusCode()).as(r.body()).isEqualTo(201);return number(r,"$.assignmentId");}
    protected void cancel(long assignment)throws Exception {var r=owner.post("/api/work-assignments/"+assignment+"/cancellation","application/json",json(Map.of("reasonCode","WEATHER","weatherReasonCode","WIND","reasonDetail","테스트 강풍 취소")),owner.csrf());assertThat(r.statusCode()).as(r.body()).isEqualTo(200);}
    protected void closeRecruitment(long s)throws Exception {String path=schedulePath(posting,s)+"/recruitment-close";var preview=ok(owner.get(path+"/preview"));var r=owner.post(path,"application/json",json(Map.of("expectedTargetsVersion",JsonPath.<String>read(preview.body(),"$.targetsVersion"))),owner.csrf(),Map.of("Idempotency-Key",UUID.randomUUID().toString()));assertThat(r.statusCode()).as(r.body()).isEqualTo(200);}
    protected void changeSchedule(long s,LocalDate date)throws Exception {var r=owner.put(schedulePath(posting,s),"application/json",json(Map.of("expectedTermsVersion",1,"workDate",date.toString(),"plannedStartAt",date.atTime(9,0).toString(),"plannedEndAt",date.atTime(18,0).toString())),owner.csrf());assertThat(r.statusCode()).as(r.body()).isEqualTo(200);}
    protected static HttpResponse<String> ok(HttpResponse<String> r){assertThat(r.statusCode()).as(r.body()).isEqualTo(200);return r;}
    protected static HttpResponse<String> privateOk(HttpResponse<String> r){ok(r);assertThat(r.headers().firstValue("Cache-Control")).hasValue("no-store");return r;}
    protected static void value(HttpResponse<String> r,String path,Object expected){Object actual=JsonPath.read(r.body(),path);if(expected instanceof Number n)assertThat(((Number)actual).longValue()).as(path).isEqualTo(n.longValue());else assertThat(actual).as(path).isEqualTo(expected);}
    protected static long number(HttpResponse<String> r,String path){return ((Number)JsonPath.read(r.body(),path)).longValue();}
    protected static List<Long> numbers(HttpResponse<String> r,String path){return JsonPath.<List<Number>>read(r.body(),path).stream().map(Number::longValue).toList();}
    protected static void error(HttpResponse<String> r,int status,String code){assertThat(r.statusCode()).as(r.body()).isEqualTo(status);value(r,"$.code",code);}
    protected static String cursor(HttpResponse<String> r){String token=JsonPath.read(r.body(),"$.nextCursor");assertThat(token).isNotBlank();return encode(token);}
    protected static String encode(String value){return URLEncoder.encode(value,StandardCharsets.UTF_8);}
    protected long insert(String sql,Object...args){var keys=new GeneratedKeyHolder();jdbc.update(c->{var stmt=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<args.length;i++)stmt.setObject(i+1,args[i]);return stmt;},keys);return java.util.Objects.requireNonNull(keys.getKey()).longValue();}
    protected List<Object> snapshot(){var result=new ArrayList<Object>();for(String table:List.of("job_posting","work_schedule","application","work_assignment","work_change","work_change_version","application_receipt","application_condition_acknowledgement","recruitment_closure","recruitment_close_receipt","farm_notification"))result.add(jdbc.queryForList("SELECT * FROM "+table+" ORDER BY id"));return result;}
}
