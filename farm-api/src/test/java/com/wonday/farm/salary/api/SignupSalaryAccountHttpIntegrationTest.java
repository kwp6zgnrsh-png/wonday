package com.wonday.farm.salary.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.reset;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static com.wonday.farm.job.testsupport.JobPostingRequests.json;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import jakarta.persistence.EntityManager;
import com.jayway.jsonpath.JsonPath;
import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.member.identity.IdentityCrypto;
import com.wonday.farm.member.identity.IdentityCryptoUnavailableException;
import com.wonday.farm.member.identity.IdentityType;
import com.wonday.farm.member.signup.dto.SignupRequest;
import com.wonday.farm.member.signup.dto.SignupResponse;
import com.wonday.farm.member.signup.service.SignupService;
import com.wonday.farm.salary.dto.SalaryAccountRequest;
import com.wonday.farm.salary.service.SalaryAccountService;
import com.wonday.farm.testsupport.FarmAuthClient;
import com.wonday.farm.testsupport.FarmIntegrationTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.wonday.farm.member.identity.NationalityType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.AopTestUtils;

// 실제 HTTP/Security/MySQL/암호화. 모든 번호·비밀번호는 합성 테스트 값이다.
// 테스트 트랜잭션 없이 HTTP 커밋을 확인하고 공통 격리 리스너가 정리한다.
@Tag("integration")
@ExtendWith(OutputCaptureExtension.class)
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
class SignupSalaryAccountHttpIntegrationTest extends FarmIntegrationTestSupport {
    private static final String SIGNUP="/api/auth/signup",ACCOUNT_PATH="/api/me/salary-account";
    private static final String PASSWORD="Test pass 123!",NUMBER="100200300400",FORMATTED="1002-0030-0400";
    private static final AtomicLong SYNTHETIC_ID=new AtomicLong(1000000000000L);
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRepository members;
    @Autowired PasswordEncoder passwords;
    @Autowired IdentityCrypto identities;
    @Autowired EntityManager entities;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired org.springframework.core.env.Environment environment;
    // 보통은 실제 메서드로 위임. 늦은 실패 사례에서만 원래 트랜잭션의 target을 가로챈다.
    @MockitoSpyBean SignupService signupService;
    @MockitoSpyBean SalaryAccountService salaryService;
    private final List<FarmAuthClient> clients=new ArrayList<>();
    private Member worker,employer;
    private FarmAuthClient me,owner;

    @BeforeEach void fixtures()throws Exception {
        worker=account(MemberRole.WORKER);employer=account(MemberRole.EMPLOYER);
        me=login(worker);owner=login(employer);
    }
    @AfterEach void closeClients(){clients.forEach(FarmAuthClient::close);}

    @ParameterizedTest @CsvSource({"WORKER,DOMESTIC","WORKER,FOREIGN","EMPLOYER,DOMESTIC","EMPLOYER,FOREIGN"})
    void signupEncryptsIdentityAndPersistsRoleWithoutPlaintext(String role,String nationality)throws Exception {
        var body=signupBody(role,nationality,false);var r=signup(anonymous(),body);created(r);long id=number(r,"$.id");
        var row=jdbc.queryForMap("SELECT * FROM member WHERE id=?",id);
        assertThat(row.get("nationality_type")).isEqualTo(nationality);String type=nationality.equals("DOMESTIC")?"RESIDENT_REGISTRATION_NUMBER":"FOREIGN_REGISTRATION_NUMBER";
        assertThat(row.get("identity_type")).isEqualTo(type);assertThat(row.get("role")).isEqualTo(role);assertThat(row.get("resident_registration_number")).isNull();
        String normalized=((String)body.get("identityNumber")).replace("-","");String ciphertext=(String)row.get("identity_ciphertext");
        assertThat(ciphertext).startsWith("v1:").doesNotContain(normalized);assertThat(row.get("identity_hmac")).isEqualTo(identities.blindIndex(normalized));
        assertThat(identities.decryptForMigration(id,IdentityType.valueOf(type),ciphertext)).isEqualTo(normalized);
        assertThatThrownBy(()->identities.decryptForMigration(id+999999,IdentityType.valueOf(type),ciphertext)).isInstanceOf(IdentityCryptoUnavailableException.class);
        assertThat(passwords.matches(PASSWORD,(String)row.get("password_hash"))).isTrue();assertThat(row.get("password_hash")).isNotEqualTo(PASSWORD);
        value(r,"$.role",role);value(r,"$.nationalityType",nationality);redacted(r,body);
    }

    @ParameterizedTest @ValueSource(strings={"WORKER","EMPLOYER"})
    void signupAccountIsEncryptedAtVersionZeroAndBothRolesCanReadIt(String role)throws Exception {
        var body=signupBody(role,"DOMESTIC",true);var r=signup(anonymous(),body);created(r);long id=number(r,"$.id");var row=accountRow(id);
        assertThat(decryptAccount((String)row.get("account_number_ciphertext"),id,"020")).isEqualTo(NUMBER);
        assertThat(row.get("account_holder_name")).isEqualTo("TEST HOLDER");assertThat(version(id)).isZero();redacted(r,body);
        var client=login((String)body.get("loginId"));
        HttpResponse<String> read=ok(client.get(ACCOUNT_PATH));
        value(read,"$.registered",true);value(read,"$.maskedAccountNumber","********0400");value(read,"$.version",0);
        value(ok(put(client,body(0))),"$.version",1);
        assertThat(accountRow(id).get("created_at")).isEqualTo(row.get("created_at"));
    }

    @Test void optionalAccountAbsentAndSignupDoesNotAuthenticateSession()throws Exception {
        var client=anonymous();var body=signupBody("WORKER","DOMESTIC",false);var r=signup(client,body);created(r);long id=number(r,"$.id");
        assertThat(count("SELECT COUNT(*) FROM member_salary_account WHERE member_id=?",id)).isZero();assertThat(client.get("/api/auth/me").statusCode()).isEqualTo(401);
        var authenticated=login((String)body.get("loginId"));var account=ok(authenticated.get(ACCOUNT_PATH));value(account,"$.registered",false);value(account,"$.version",0);
    }

    @Test void signupNormalizesLoginNamePhoneButDoesNotTrimPassword()throws Exception {
        var body=signupBody("WORKER","DOMESTIC",false);String login=(String)body.get("loginId");body.put("loginId","  "+login+"  ");body.put("name","  TEST PERSON  ");body.put("phone","010 - 1234 - 5678");body.put("password"," "+PASSWORD+" ");
        var r=signup(anonymous(),body);created(r);var row=jdbc.queryForMap("SELECT * FROM member WHERE id=?",number(r,"$.id"));
        assertThat(row.get("login_id")).isEqualTo(login);assertThat(row.get("name")).isEqualTo("TEST PERSON");assertThat(row.get("phone")).isEqualTo("01012345678");assertThat(passwords.matches(" "+PASSWORD+" ",(String)row.get("password_hash"))).isTrue();
        var c=anonymous();assertThat(c.login(login," "+PASSWORD+" ",c.csrf()).statusCode()).isEqualTo(204);
    }

    @Test void duplicateLoginIsRejectedWithoutSavingIdentityOrAccount()throws Exception {
        var first=signupBody("WORKER","DOMESTIC",true);created(signup(anonymous(),first));var second=signupBody("EMPLOYER","FOREIGN",true);second.put("loginId",first.get("loginId"));var before=snapshot();
        error(signup(anonymous(),second),409,"LOGIN_ID_ALREADY_EXISTS");assertThat(snapshot()).isEqualTo(before);
    }

    @Test void normalizedIdentityCannotBeRegisteredAgainAcrossNationalityTypes()throws Exception {
        var first=signupBody("WORKER","DOMESTIC",true);created(signup(anonymous(),first));var second=signupBody("WORKER","FOREIGN",true);second.put("identityNumber",((String)first.get("identityNumber")).replace("-",""));var before=snapshot();
        error(signup(anonymous(),second),409,"IDENTITY_ALREADY_EXISTS");assertThat(snapshot()).isEqualTo(before);
    }

    @Test void legacyPlaintextIdentityBlocksDuplicateWithoutAutomaticMigration()throws Exception {
        var body=signupBody("WORKER","FOREIGN",true);jdbc.update("UPDATE member SET resident_registration_number=? WHERE id=?",body.get("identityNumber"),worker.getId());var before=snapshot();
        error(signup(anonymous(),body),409,"IDENTITY_ALREADY_EXISTS");assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(strings={"role","nationality","identity","phone","numericPhone","blankName","passwordBytes","missingLogin","accountBank","accountNumber","accountHolder"})
    void invalidSignupDoesNotCreatePartialMember(String invalid)throws Exception {
        var body=signupBody("WORKER","DOMESTIC",true);switch(invalid){case "role" -> body.put("role","ADMIN");case "nationality" -> body.put("nationalityType","UNKNOWN");case "identity" -> body.put("identityNumber","123");case "phone" -> body.put("phone","abc");case "numericPhone" -> body.put("phone",123);case "blankName" -> body.put("name"," ");case "passwordBytes" -> body.put("password","가".repeat(25));case "missingLogin" -> body.remove("loginId");case "accountBank" -> nestedAccount(body).put("bankCode","02");case "accountNumber" -> nestedAccount(body).put("accountNumber","****0400");case "accountHolder" -> nestedAccount(body).put("accountHolderName"," ");default -> throw new AssertionError(invalid);}
        var before=snapshot();var r=signup(anonymous(),body);error(r,400,"INVALID_REQUEST");redacted(r,body);assertThat(snapshot()).isEqualTo(before);
    }

    @Test void signupRequiresCsrfBeforeAnyMemberWrite()throws Exception {
        var body=signupBody("WORKER","DOMESTIC",true);var before=snapshot();var r=anonymous().post(SIGNUP,"application/json",json(body),null);assertThat(r.statusCode()).isEqualTo(403);assertThat(snapshot()).isEqualTo(before);
    }

    @Test void failureAfterSignupFlushRollsBackMemberIdentityAndAccountAndAllowsRetry()throws Exception {
        var body=signupBody("WORKER","DOMESTIC",true);var before=snapshot();var reached=new AtomicBoolean();var target=signupTarget();
        doAnswer(invocation->{var saved=(SignupResponse)invocation.callRealMethod();entities.flush();assertThat(count("SELECT COUNT(*) FROM member WHERE id=? AND identity_ciphertext IS NOT NULL AND identity_hmac IS NOT NULL",saved.id())).isEqualTo(1);assertThat(count("SELECT COUNT(*) FROM member_salary_account WHERE member_id=?",saved.id())).isEqualTo(1);reached.set(true);throw new IllegalStateException("test-only failure after signup flush");}).when(target).signup(any(SignupRequest.class));
        try{error(signup(anonymous(),body),500,"INTERNAL_SERVER_ERROR");assertThat(reached).isTrue();assertThat(snapshot()).isEqualTo(before);}finally{reset(target);}
        created(signup(anonymous(),body));assertThat(count("SELECT COUNT(*) FROM member WHERE login_id=?",body.get("loginId"))).isEqualTo(1);
    }

    @ParameterizedTest @ValueSource(strings={"login","identity"}) @Timeout(45)
    void concurrentSignupHasOneWinnerAndOneDuplicateWithoutOrphans(String duplicate)throws Exception {
        var a=signupBody("WORKER","DOMESTIC",true);var b=signupBody("WORKER","DOMESTIC",true);if(duplicate.equals("login"))b.put("loginId",a.get("loginId"));else b.put("identityNumber",a.get("identityNumber"));
        var one=anonymous();var two=anonymous();var c1=one.csrf();var c2=two.csrf();long beforeMembers=count("SELECT COUNT(*) FROM member"),beforeAccounts=count("SELECT COUNT(*) FROM member_salary_account");
        var results=parallel(()->one.post(SIGNUP,"application/json",json(a),c1),()->two.post(SIGNUP,"application/json",json(b),c2));
        assertThat(results.stream().map(HttpResponse::statusCode).toList()).containsExactlyInAnyOrder(201,409);error(results.stream().filter(r->r.statusCode()==409).findFirst().orElseThrow(),409,duplicate.equals("login")?"LOGIN_ID_ALREADY_EXISTS":"IDENTITY_ALREADY_EXISTS");
        assertThat(count("SELECT COUNT(*) FROM member")).isEqualTo(beforeMembers+1);assertThat(count("SELECT COUNT(*) FROM member_salary_account")).isEqualTo(beforeAccounts+1);
    }

    @Test void emptyAccountResponseIsNoStoreAtVersionZeroAndReadDoesNotWrite()throws Exception {
        var before=snapshot();var r=ok(me.get(ACCOUNT_PATH));value(r,"$.registered",false);value(r,"$.version",0);for(String f:List.of("bankCode","maskedAccountNumber","accountHolderName"))value(r,"$."+f,null);assertThat(snapshot()).isEqualTo(before);
    }

    @Test void firstReplaceEncryptsNormalizedAccountAndReturnsOnlyMaskedFields()throws Exception {
        var r=ok(put(me,body(0)));value(r,"$.registered",true);value(r,"$.version",1);value(r,"$.bankCode","020");value(r,"$.maskedAccountNumber","********0400");value(r,"$.accountHolderName","TEST HOLDER");
        var row=accountRow(worker.getId());String ciphertext=(String)row.get("account_number_ciphertext");assertThat(ciphertext).startsWith("v1:").doesNotContain(NUMBER,FORMATTED);assertThat(decryptAccount(ciphertext,worker.getId(),"020")).isEqualTo(NUMBER);
        var fields=JsonPath.<Map<String,Object>>read(r.body(),"$").keySet();assertThat(fields).containsExactlyInAnyOrder("registered","bankCode","maskedAccountNumber","accountHolderName","version");safe(r);assertThat(version(worker.getId())).isEqualTo(1);
        assertThat(JsonPath.<Object>read(ok(me.get(ACCOUNT_PATH)).body(),"$")).isEqualTo(JsonPath.<Object>read(r.body(),"$"));
    }

    @Test void replacementKeepsOneAccountAndCreationTimeButChangesCiphertextAndVersion()throws Exception {
        ok(put(me,body(0)));var before=accountRow(worker.getId());var request=body(1);request.put("accountNumber","7777-8888-9999");request.put("bankCode","004");
        var r=ok(put(me,request));value(r,"$.version",2);value(r,"$.maskedAccountNumber","********9999");var after=accountRow(worker.getId());assertThat(after.get("created_at")).isEqualTo(before.get("created_at"));assertThat(after.get("account_number_ciphertext")).isNotEqualTo(before.get("account_number_ciphertext"));assertThat(count("SELECT COUNT(*) FROM member_salary_account WHERE member_id=?",worker.getId())).isEqualTo(1);
        assertThat(decryptAccount((String)after.get("account_number_ciphertext"),worker.getId(),"004")).isEqualTo("777788889999");
    }

    @Test void sameContentWithStaleVersionConflictsAndCurrentVersionCreatesNewRevision()throws Exception {
        ok(put(me,body(0)));var before=snapshot();error(put(me,body(0)),409,"SALARY_ACCOUNT_VERSION_CONFLICT");assertThat(snapshot()).isEqualTo(before);
        var ciphertext=accountRow(worker.getId()).get("account_number_ciphertext");value(ok(put(me,body(1))),"$.version",2);assertThat(accountRow(worker.getId()).get("account_number_ciphertext")).isNotEqualTo(ciphertext);
    }

    @Test void deleteRetainsMemberVersionAndRepeatedDeleteOfAbsentAccountIsNoop()throws Exception {
        ok(put(me,body(0)));removed(remove(me,"version=1",true));var r=ok(me.get(ACCOUNT_PATH));value(r,"$.registered",false);value(r,"$.version",2);var before=snapshot();removed(remove(me,"version=1",true));assertThat(snapshot()).isEqualTo(before);
    }

    @Test void staleRequestsCannotReplaceOrDeleteReregisteredAccount()throws Exception {
        ok(put(me,body(0)));removed(remove(me,"version=1",true));error(put(me,body(0)),409,"SALARY_ACCOUNT_VERSION_CONFLICT");value(ok(put(me,body(2))),"$.version",3);var before=snapshot();error(remove(me,"version=1",true),409,"SALARY_ACCOUNT_VERSION_CONFLICT");assertThat(snapshot()).isEqualTo(before);
    }

    @Test void deletingNeverRegisteredAccountDoesNotIncreaseVersion()throws Exception {
        var before=snapshot();removed(remove(me,"version=0",true));removed(remove(me,"version=999",true));assertThat(snapshot()).isEqualTo(before);
    }

    @Test void sameAccountNumberAcrossMembersUsesDifferentCiphertextAndOwnScopeOnly()throws Exception {
        ok(put(me,body(0)));var other=account(MemberRole.WORKER);var client=login(other);var request=body(0);request.put("accountNumber","5555-6666-7777");ok(put(client,request));var row=accountRow(other.getId());
        value(ok(me.get(ACCOUNT_PATH+"?memberId="+other.getId())),"$.maskedAccountNumber","********0400");assertThat(accountRow(other.getId())).isEqualTo(row);
        ok(put(client,body(1)));String mine=(String)accountRow(worker.getId()).get("account_number_ciphertext"),theirs=(String)accountRow(other.getId()).get("account_number_ciphertext");assertThat(mine).isNotEqualTo(theirs);assertThat(decryptAccount(theirs,other.getId(),"020")).isEqualTo(NUMBER);
    }

    @Test void employerManagesOnlyOwnAccountAndAnonymousCannotAccessAccounts()throws Exception {
        ok(put(me,body(0)));
        Map<String,Object> workerAccount=accountRow(worker.getId());
        long workerVersion=version(worker.getId());
        // 다른 회원 ID를 넘겨도 고용주 본인의 계좌만 조회·변경한다.
        value(ok(owner.get(ACCOUNT_PATH+"?memberId="+worker.getId())),"$.registered",false);
        value(ok(put(owner,body(0))),"$.registered",true);
        assertThat(accountRow(worker.getId())).isEqualTo(workerAccount);
        assertThat(version(worker.getId())).isEqualTo(workerVersion);
        assertThat(count("SELECT COUNT(*) FROM member_salary_account WHERE member_id=?",employer.getId())).isEqualTo(1);
        removed(remove(owner,"version=1",true));
        assertThat(accountRow(worker.getId())).isEqualTo(workerAccount);
        assertThat(version(worker.getId())).isEqualTo(workerVersion);

        List<Object> before=snapshot();
        FarmAuthClient unauthenticated=anonymous();
        assertThat(unauthenticated.get(ACCOUNT_PATH).statusCode()).isEqualTo(401);
        assertThat(put(unauthenticated,body(0)).statusCode()).isEqualTo(401);
        assertThat(remove(unauthenticated,"version=0",true).statusCode()).isEqualTo(401);
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test void accountWritesRequireCsrfAndCannotTrustExistingLoginAlone()throws Exception {
        ok(put(me,body(0)));var before=snapshot();assertThat(me.put(ACCOUNT_PATH,"application/json",json(body(1)),null).statusCode()).isEqualTo(403);assertThat(remove(me,"version=1",false).statusCode()).isEqualTo(403);assertThat(snapshot()).isEqualTo(before);
    }

    @Test void databaseRoleChangeAllowsEligibleRolesAndRejectsUnsupportedRole()throws Exception {
        ok(put(me,body(0)));
        jdbc.update("UPDATE member SET role='EMPLOYER' WHERE id=?",worker.getId());
        value(ok(me.get(ACCOUNT_PATH)),"$.registered",true);
        value(ok(put(me,body(1))),"$.version",2);
        removed(remove(me,"version=2",true));
        value(ok(put(me,body(3))),"$.version",4);

        // 세션의 과거 WORKER 권한만으로 현재 DB의 부적격 역할을 우회할 수 없다.
        jdbc.update("UPDATE member SET role='OTHER' WHERE id=?",worker.getId());
        List<Object> before=snapshot();
        error(me.get(ACCOUNT_PATH),403,"FARM_MEMBER_ROLE_REQUIRED");
        error(put(me,body(4)),403,"FARM_MEMBER_ROLE_REQUIRED");
        error(remove(me,"version=4",true),403,"FARM_MEMBER_ROLE_REQUIRED");
        assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(strings={"missingVersion","negativeVersion","stringVersion","decimalVersion","bank","numericBank","number","maskedNumber","blankHolder"})
    void invalidAccountPayloadPreservesOriginalAccount(String invalid)throws Exception {
        ok(put(me,body(0)));var request=body(1);switch(invalid){case "missingVersion" -> request.remove("version");case "negativeVersion" -> request.put("version",-1);case "stringVersion" -> request.put("version","1");case "decimalVersion" -> request.put("version",1.5);case "bank" -> request.put("bankCode","20");case "numericBank" -> request.put("bankCode",20);case "number" -> request.put("accountNumber","a123");case "maskedNumber" -> request.put("accountNumber","****0400");case "blankHolder" -> request.put("accountHolderName"," ");default -> throw new AssertionError(invalid);}
        var before=snapshot();error(put(me,request),400,"INVALID_REQUEST");assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(strings={"","version=-1","version=1.5","version=1&version=1","version=9223372036854775808"})
    void invalidDeleteVersionPreservesAccount(String query)throws Exception {
        ok(put(me,body(0)));var before=snapshot();error(remove(me,query,true),400,"INVALID_REQUEST");assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(booleans={false,true})
    void exhaustedVersionDoesNotWrapOrPermitMutation(boolean registered)throws Exception {
        if(registered)ok(put(me,body(0)));jdbc.update("UPDATE member SET salary_account_version=? WHERE id=?",Long.MAX_VALUE,worker.getId());var before=snapshot();error(put(me,body(Long.MAX_VALUE)),503,"SERVICE_UNAVAILABLE");
        if(registered)error(remove(me,"version="+Long.MAX_VALUE,true),503,"SERVICE_UNAVAILABLE");else removed(remove(me,"version="+Long.MAX_VALUE,true));assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(strings={"format","tamper","otherMember","otherBank"})
    void corruptOrReboundCiphertextFailsClosedWithoutReturningSecrets(String kind)throws Exception {
        ok(put(me,body(0)));String ciphertext=(String)accountRow(worker.getId()).get("account_number_ciphertext");
        switch(kind){case "format" -> ciphertext="v1:bad";case "tamper" -> {byte[] packed=Base64.getUrlDecoder().decode(ciphertext.substring(3));packed[0]^=1;ciphertext="v1:"+Base64.getUrlEncoder().withoutPadding().encodeToString(packed);}case "otherMember" -> {var other=account(MemberRole.WORKER);ok(put(login(other),body(0)));ciphertext=(String)accountRow(other.getId()).get("account_number_ciphertext");}case "otherBank" -> jdbc.update("UPDATE member_salary_account SET bank_code='004' WHERE member_id=?",worker.getId());default -> throw new AssertionError(kind);}
        jdbc.update("UPDATE member_salary_account SET account_number_ciphertext=? WHERE member_id=?",ciphertext,worker.getId());var before=snapshot();error(me.get(ACCOUNT_PATH),503,"SERVICE_UNAVAILABLE");assertThat(snapshot()).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(booleans={false,true})
    void failureAfterAccountFlushRollsBackBothAccountAndMemberVersion(boolean existing)throws Exception {
        if(existing)ok(put(me,body(0)));long old=existing?1:0;var before=snapshot();var reached=new AtomicBoolean();var target=salaryTarget();var request=body(old);request.put("accountNumber","7777-8888-9999");
        doAnswer(invocation->{var result=invocation.callRealMethod();entities.flush();assertThat(version(worker.getId())).isEqualTo(old+1);assertThat(count("SELECT COUNT(*) FROM member_salary_account WHERE member_id=?",worker.getId())).isEqualTo(1);reached.set(true);throw new IllegalStateException("test-only failure after account flush");}).when(target).replace(anyLong(),any(SalaryAccountRequest.class));
        try{error(put(me,request),500,"INTERNAL_SERVER_ERROR");assertThat(reached).isTrue();assertThat(snapshot()).isEqualTo(before);}finally{reset(target);}
        value(ok(put(me,request)),"$.version",old+1);
    }

    @Test void failureAfterDeleteFlushRestoresDeletedRowAndMemberVersion()throws Exception {
        ok(put(me,body(0)));var before=snapshot();var reached=new AtomicBoolean();var target=salaryTarget();
        doAnswer(invocation->{invocation.callRealMethod();entities.flush();assertThat(version(worker.getId())).isEqualTo(2);assertThat(count("SELECT COUNT(*) FROM member_salary_account WHERE member_id=?",worker.getId())).isZero();reached.set(true);throw new IllegalStateException("test-only failure after account delete flush");}).when(target).remove(anyLong(),anyLong());
        try{error(remove(me,"version=1",true),500,"INTERNAL_SERVER_ERROR");assertThat(reached).isTrue();assertThat(snapshot()).isEqualTo(before);}finally{reset(target);}
        removed(remove(me,"version=1",true));assertThat(version(worker.getId())).isEqualTo(2);
    }

    @ParameterizedTest @ValueSource(strings={"create","replace","deleteReplace"}) @Timeout(45)
    void concurrentAccountWritesHaveOneWinnerAndOneVersionConflict(String kind)throws Exception {
        if(!kind.equals("create"))ok(put(me,body(0)));long old=kind.equals("create")?0:1;var other=login(worker);var c1=me.csrf();var c2=other.csrf();
        var a=body(old);var b=body(old);b.put("accountNumber","7777-8888-9999");
        var results=parallel(()->kind.equals("deleteReplace")?removeWithToken(me,"version="+old,c1):me.put(ACCOUNT_PATH,"application/json",json(a),c1),()->other.put(ACCOUNT_PATH,"application/json",json(b),c2));
        assertThat(results.stream().filter(r->r.statusCode()==409).count()).isEqualTo(1);var winner=results.stream().filter(r->r.statusCode()!=409).findFirst().orElseThrow();assertThat(winner.statusCode()).isIn(200,204);error(results.stream().filter(r->r.statusCode()==409).findFirst().orElseThrow(),409,"SALARY_ACCOUNT_VERSION_CONFLICT");
        assertThat(version(worker.getId())).isEqualTo(old+1);assertThat(count("SELECT COUNT(*) FROM member_salary_account WHERE member_id=?",worker.getId())).isEqualTo(winner.statusCode()==204?0:1);
        var read=ok(me.get(ACCOUNT_PATH));value(read,"$.version",old+1);value(read,"$.registered",winner.statusCode()!=204);
        if(winner.statusCode()==200)assertThat(JsonPath.<Object>read(read.body(),"$")).isEqualTo(JsonPath.<Object>read(winner.body(),"$"));
    }

    @Test void duplicateMaskingMatchesProductionAndPreservesDiagnosticLogs(CapturedOutput output) {
        // YAML을 파싱만 한다. 운영 .env import·datasource를 기동하지 않는다.
        var yaml=new YamlPropertiesFactoryBean();yaml.setResources(new ClassPathResource("application.yaml"));var production=java.util.Objects.requireNonNull(yaml.getObject());
        for(String sink:List.of("console","file")) {
            String key="logging.pattern."+sink;
            assertThat(production.getProperty(key)).as("production/isolated "+sink).isEqualTo(environment.getProperty(key)).contains("%replace(","[redacted]","%wEx");
        }
        var logger=org.slf4j.LoggerFactory.getLogger("org.hibernate.orm.jdbc.error");
        assertThat(logger.isWarnEnabled()).isTrue();assertThat(logger.isErrorEnabled()).isTrue();
        int start=output.getAll().length();String synthetic="synthetic-duplicate-value-for-log-regression";
        logger.warn("SQL Error: 1062, SQLState: 23000 Duplicate entry '{}' for key 'member.uq_member_identity_hmac'",synthetic);
        logger.warn("SQL diagnostic sentinel without duplicate value");
        logger.warn("SQL diagnostic throwable sentinel",new IllegalStateException("synthetic-diagnostic-stack-sentinel"));
        assertThat(output.getAll().substring(start)).contains("1062","23000","member.uq_member_identity_hmac","WARN","[redacted]","SQL diagnostic sentinel without duplicate value","IllegalStateException","synthetic-diagnostic-stack-sentinel").doesNotContain(synthetic);
    }

    @Test void realDuplicateIdentityFlushDoesNotLogBlindIndexOrLoginId(CapturedOutput output)throws Exception {
        var body=signupBody("WORKER","DOMESTIC",false);created(signup(anonymous(),body));
        String normalized=((String)body.get("identityNumber")).replace("-","");
        String hmac=identities.blindIndex(normalized),duplicateLogin="duplicate-log-it-"+UUID.randomUUID();
        var before=snapshot();int logStart=output.getAll().length();
        // 사전 SELECT를 우회해 실제 UNIQUE 충돌을 강제하는 DB 제약 회귀다.
        assertThatThrownBy(()->new TransactionTemplate(transactionManager).executeWithoutResult(status->{
            var duplicate=members.saveAndFlush(new Member(duplicateLogin,passwords.encode(PASSWORD),"SYNTHETIC DUPLICATE",MemberRole.WORKER));
            duplicate.assignIdentity(identities.protect(duplicate.getId(),NationalityType.DOMESTIC,normalized));
            members.flush();
        })).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(snapshot()).isEqualTo(before);
        assertThat(output.getAll().substring(logStart)).contains("[redacted]","uq_member_identity_hmac").doesNotContain(hmac,normalized,(String)body.get("identityNumber"),duplicateLogin,(String)body.get("loginId"));
    }

    @ParameterizedTest(name="multiline login masking [{index}]")
    @ValueSource(strings={"\n","\r\n","\r","\u2028","\u2029"})
    void realMultilineLoginUniqueConflictMasksConsoleAndFile(String separator,
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory, CapturedOutput output)throws Exception {
        String front="mask-front-"+UUID.randomUUID().toString().substring(0,12);
        String back="mask-back-"+UUID.randomUUID().toString().substring(0,12);
        String login=front+separator+back;
        String encoded=passwords.encode(PASSWORD);
        members.saveAndFlush(new Member(login,encoded,"SYNTHETIC MULTILINE",MemberRole.WORKER));
        var before=snapshot();
        int start=output.getAll().length();
        var context=(ch.qos.logback.classic.LoggerContext)org.slf4j.LoggerFactory.getILoggerFactory();
        var root=context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        var encoder=new ch.qos.logback.classic.encoder.PatternLayoutEncoder();
        encoder.setContext(context);
        encoder.setCharset(StandardCharsets.UTF_8);
        encoder.setPattern(environment.getRequiredProperty("logging.pattern.file"));
        encoder.start();
        var sink=new ch.qos.logback.core.FileAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
        var file=directory.resolve("synthetic-login-unique.log");
        sink.setContext(context);sink.setName("test-only-multiline-login");sink.setFile(file.toString());
        sink.setAppend(false);sink.setEncoder(encoder);sink.start();root.addAppender(sink);
        try {
            assertThat(sink.isStarted()).isTrue();
            // 사전 조회를 우회해 실제 MySQL UNIQUE 예외가 Hibernate 로그까지 도달하게 한다.
            assertThatThrownBy(()->new TransactionTemplate(transactionManager).executeWithoutResult(status->{
                members.saveAndFlush(new Member(login,encoded,"SYNTHETIC CONFLICT",MemberRole.WORKER));
            })).isInstanceOf(DataIntegrityViolationException.class);
            assertThat(snapshot()).isEqualTo(before);
        } finally {
            root.detachAppender(sink);sink.stop();encoder.stop();
        }
        String console=output.getAll().substring(start);
        String written=java.nio.file.Files.readString(file,StandardCharsets.UTF_8);
        for(String emitted:List.of(console,written)) {
            assertThat(emitted).contains("1062","23000","uq_member_login","[redacted]")
                .doesNotContain(login,front,back);
        }
    }

    private Member account(MemberRole role){return members.saveAndFlush(new Member("account-it-"+UUID.randomUUID(),passwords.encode(PASSWORD),"TEST MEMBER","01012345678",role));}
    private FarmAuthClient anonymous(){var c=new FarmAuthClient(port);clients.add(c);return c;}
    private FarmAuthClient login(Member member)throws Exception{return login(member.getLoginId());}
    private FarmAuthClient login(String login)throws Exception{var c=anonymous();assertThat(c.login(login,PASSWORD,c.csrf()).statusCode()).isEqualTo(204);return c;}
    private Map<String,Object> signupBody(String role,String nationality,boolean withAccount){var b=new LinkedHashMap<String,Object>();b.put("loginId","signup-it-"+UUID.randomUUID());b.put("password",PASSWORD);b.put("name","TEST PERSON");b.put("phone","010-1234-5678");b.put("role",role);b.put("nationalityType",nationality);String identity=String.format(Locale.ROOT,"%013d",SYNTHETIC_ID.incrementAndGet());b.put("identityNumber",identity.substring(0,6)+"-"+identity.substring(6));if(withAccount){var a=body(0);a.remove("version");b.put("salaryAccount",a);}return b;}
    @SuppressWarnings("unchecked") private static Map<String,Object> nestedAccount(Map<String,Object> body){return (Map<String,Object>)body.get("salaryAccount");}
    private static Map<String,Object> body(long version){var b=new LinkedHashMap<String,Object>();b.put("bankCode","020");b.put("accountNumber",FORMATTED);b.put("accountHolderName","  TEST HOLDER  ");b.put("version",version);return b;}
    private HttpResponse<String> signup(FarmAuthClient c,Map<String,Object> request)throws Exception{return c.post(SIGNUP,"application/json",json(request),c.csrf());}
    private HttpResponse<String> put(FarmAuthClient c,Map<String,Object> request)throws Exception{return c.put(ACCOUNT_PATH,"application/json",json(request),c.csrf());}
    // 기존 FarmAuthClient를 변경하지 않고 같은 세션/CSRF를 전달하는 DELETE 전용 요청이다.
    private HttpResponse<String> remove(FarmAuthClient c,String query,boolean csrf)throws Exception{return removeWithToken(c,query,csrf?c.csrf():null);}
    private HttpResponse<String> removeWithToken(FarmAuthClient c,String query,FarmAuthClient.CsrfHeader token)throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+ACCOUNT_PATH+(query.isEmpty()?"":"?"+query))).timeout(Duration.ofSeconds(10)).header("Cookie",FarmAuthClient.SESSION_COOKIE+"="+c.sessionId());if(token!=null)request.header(token.name(),token.value());
        try(var client=HttpClient.newHttpClient()){return client.send(request.DELETE().build(),HttpResponse.BodyHandlers.ofString());}
    }
    private static void created(HttpResponse<String> r){assertThat(r.statusCode()).as(r.body()).isEqualTo(201);}
    private static HttpResponse<String> ok(HttpResponse<String> r){assertThat(r.statusCode()).as(r.body()).isEqualTo(200);assertThat(r.headers().firstValue("Cache-Control")).hasValue("no-store");safe(r);return r;}
    private static void removed(HttpResponse<String> r){assertThat(r.statusCode()).as(r.body()).isEqualTo(204);assertThat(r.headers().firstValue("Cache-Control")).hasValue("no-store");assertThat(r.body()).isEmpty();}
    private static void error(HttpResponse<String> r,int status,String code){assertThat(r.statusCode()).as(r.body()).isEqualTo(status);value(r,"$.code",code);if(r.uri().getPath().equals(ACCOUNT_PATH))assertThat(r.headers().firstValue("Cache-Control")).hasValue("no-store");safe(r);}
    private static void value(HttpResponse<String> r,String path,Object expected){Object actual=JsonPath.read(r.body(),path);if(expected instanceof Number n)assertThat(((Number)actual).longValue()).as(path).isEqualTo(n.longValue());else assertThat(actual).as(path).isEqualTo(expected);}
    private static long number(HttpResponse<String> r,String path){return ((Number)JsonPath.read(r.body(),path)).longValue();}
    private static void safe(HttpResponse<String> r){assertThat(r.body()).doesNotContain(NUMBER,FORMATTED,"777788889999","7777-8888-9999","555566667777","5555-6666-7777",PASSWORD,"identityNumber","identity_ciphertext","identity_hmac","account_number_ciphertext","v1:","test-only failure");}
    private static void redacted(HttpResponse<String> r,Map<String,Object> body){safe(r);Object identity=body.get("identityNumber");if(identity instanceof String value&&value.length()>6)assertThat(r.body()).doesNotContain(value,value.replace("-",""));}
    private long version(long id){return jdbc.queryForObject("SELECT salary_account_version FROM member WHERE id=?",Long.class,id);}
    private Map<String,Object> accountRow(long id){return jdbc.queryForMap("SELECT * FROM member_salary_account WHERE member_id=?",id);}
    private long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private List<Object> snapshot(){return List.of(jdbc.queryForList("SELECT * FROM member ORDER BY id"),jdbc.queryForList("SELECT * FROM member_salary_account ORDER BY member_id"));}
    private SignupService signupTarget(){var target=AopTestUtils.<SignupService>getUltimateTargetObject(signupService);assertThat(mockingDetails(target).isSpy()).isTrue();return target;}
    private SalaryAccountService salaryTarget(){var target=AopTestUtils.<SalaryAccountService>getUltimateTargetObject(salaryService);assertThat(mockingDetails(target).isSpy()).isTrue();return target;}
    // 격리 프로필의 테스트 키로 JDK AES-GCM을 직접 사용해 DB 암호문/AAD를 확인한다.
    private String decryptAccount(String encoded,long memberId,String bank)throws Exception {byte[] packed=Base64.getUrlDecoder().decode(encoded.substring(3));var cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(Base64.getDecoder().decode(environment.getRequiredProperty("farm.salary-account.encryption-key")),"AES"),new GCMParameterSpec(128,Arrays.copyOf(packed,12)));cipher.updateAAD(("farm/member/salary-account/v1:"+memberId+":"+bank).getBytes(StandardCharsets.US_ASCII));return new String(cipher.doFinal(packed,12,packed.length-12),StandardCharsets.US_ASCII);}
    private static List<HttpResponse<String>> parallel(java.util.concurrent.Callable<HttpResponse<String>> first,java.util.concurrent.Callable<HttpResponse<String>> second)throws Exception {
        var ready=new CountDownLatch(2);var gate=new CountDownLatch(1);try(var pool=Executors.newFixedThreadPool(2)){
            var a=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return first.call();});var b=pool.submit(()->{ready.countDown();if(!gate.await(10,TimeUnit.SECONDS))throw new AssertionError("gate");return second.call();});
            try{assertThat(ready.await(10,TimeUnit.SECONDS)).isTrue();gate.countDown();return List.of(a.get(20,TimeUnit.SECONDS),b.get(20,TimeUnit.SECONDS));}finally{gate.countDown();a.cancel(true);b.cancel(true);pool.shutdownNow();}
        }
    }
}
