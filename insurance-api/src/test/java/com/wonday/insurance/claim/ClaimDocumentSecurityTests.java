package com.wonday.insurance.claim;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.jayway.jsonpath.JsonPath;
import java.sql.Statement;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
@SpringBootTest(properties={"insurance.farm.polling.enabled=false","insurance.admin-public.enabled=true"})
@AutoConfigureMockMvc
class ClaimDocumentSecurityTests {
 static final String PASSWORD="test-password";
 static final Instant NOW=Instant.parse("2026-11-28T03:00:00Z");
 @Autowired MockMvc mvc; @Autowired JdbcTemplate jdbc; @Autowired ObjectMapper json;
 @MockitoSpyBean ClaimRepository claims; @Autowired ClaimHistoryRepository history;
 Account one,two,admin; long versionId; int sequence=9000;
 @BeforeEach void prepare() throws Exception {
  one=account("owner",false);two=account("other",false);admin=account("reviewer",true);sequence=Math.toIntExact(one.id()*100+9000);
  long product=insert("insert into insurance_product(product_code,name,description,status) values (?,'test','test','ACTIVE')",UUID.randomUUID().toString());
  versionId=insert("insert into product_version(product_id,version_no,sales_start_at,terms_text,premium_terms,eligible_work_groups_json,station_selection_rule,window_rule,index_rules_json,payout_rules_json) values (?,1,'2026-01-01','terms','{}','[]','{}','{}','{}','{}')",product);
 }
 String path(long id){return "/api/claims/"+id+"/documents";}
 MockMultipartFile file(){return new MockMultipartFile("file","evidence.pdf","application/pdf","%PDF-1.7".getBytes());}
 int upload(long claimId,Account who,UUID key) throws Exception {return mvc.perform(multipart(path(claimId)).file(file()).session(who.session()).with(csrf()).header("Idempotency-Key",key)).andReturn().getResponse().getStatus();}
 @Test void securityFilterAllowsOwnedDocumentsAndRequiresOwnerAuthenticationAndCsrf() throws Exception {
  var c=claim(one,"REVIEWING");String p=path(c.id());
  mvc.perform(get(p).session(one.session())).andExpect(status().isOk());
  assertThat(upload(c.id(),one,UUID.randomUUID())).isEqualTo(201);
  mvc.perform(get(p).session(two.session())).andExpect(status().isNotFound());
  assertThat(upload(c.id(),two,UUID.randomUUID())).isEqualTo(404);
  mvc.perform(get(p)).andExpect(status().isUnauthorized());
  mvc.perform(multipart(p).file(file()).with(csrf()).header("Idempotency-Key",UUID.randomUUID())).andExpect(status().isUnauthorized());
  mvc.perform(multipart(p).file(file()).session(one.session()).header("Idempotency-Key",UUID.randomUUID())).andExpect(status().isForbidden());
 }
 @Test void reviewerCanDownloadExactBytesButWorkersAndPublicAdminCannot() throws Exception {
  var c=claim(one,"REVIEWING");assertThat(upload(c.id(),one,UUID.randomUUID())).isEqualTo(201);
  String p="/api/admin/claims/"+c.id()+"/documents";
  mvc.perform(get(p).session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("evidence.pdf"));
  long doc=jdbc.queryForObject("select id from claim_document where claim_case_id=?",Long.class,c.id());
  mvc.perform(get(p+"/"+doc).session(admin.session())).andExpect(status().isOk()).andExpect(content().bytes("%PDF-1.7".getBytes())).andExpect(header().string("X-Content-Type-Options","nosniff"));
  mvc.perform(get(p).session(one.session())).andExpect(status().isForbidden());
  mvc.perform(get(p+"/"+doc).session(one.session())).andExpect(status().isForbidden());
  var publicSession=(MockHttpSession)mvc.perform(post("/api/auth/admin-demo-session").with(csrf())).andExpect(status().isOk()).andReturn().getRequest().getSession(false);
  mvc.perform(get(p).session(publicSession)).andExpect(status().isForbidden());
  mvc.perform(get(p+"/"+doc).session(publicSession)).andExpect(status().isForbidden());
  mvc.perform(get(p+"/999999999").session(admin.session())).andExpect(status().isNotFound());
 }
 @Test void committedUploadCanBeRetriedWithoutConsumingAnotherSlot() throws Exception {
  var c=claim(one,"REVIEWING");UUID key=UUID.randomUUID();
  assertThat(upload(c.id(),one,key)).isEqualTo(201); // response discarded by client
  assertThat(upload(c.id(),one,key)).isEqualTo(200);
  assertThat(jdbc.queryForObject("select count(*) from claim_document where claim_case_id=?",Long.class,c.id())).isEqualTo(1);
  mvc.perform(multipart(path(c.id())).file(new MockMultipartFile("file","different.pdf","application/pdf","%PDF-other".getBytes())).session(one.session()).with(csrf()).header("Idempotency-Key",key)).andExpect(status().isConflict());
 }
 @Test void repeatableReadWithNineteenRowsOnlyAllowsOneConcurrentUpload() throws Exception {
  var c=claim(one,"REVIEWING");
  assertThat(jdbc.queryForObject("select @@transaction_isolation",String.class)).isEqualTo("REPEATABLE-READ");
  for(int i=0;i<19;i++) jdbc.update("insert into claim_document(claim_case_id,file_name,content_type,file_size,file_content) values (?,'seed.pdf','application/pdf',8,?)",c.id(),"%PDF-1.7".getBytes());
  var firstLocked=new CountDownLatch(1);var secondAttempted=new CountDownLatch(1);var release=new CountDownLatch(1);var first=new AtomicBoolean(true);
  var original=mockingDetails(claims).getMockCreationSettings().getDefaultAnswer();
  doAnswer(call->{if(first.compareAndSet(true,false)){Object value=original.answer(call);firstLocked.countDown();assertThat(release.await(15,TimeUnit.SECONDS)).isTrue();return value;}secondAttempted.countDown();return original.answer(call);}).when(claims).lockById(c.id());
  var pool=Executors.newFixedThreadPool(2);
  try {
   var a=pool.submit(()->upload(c.id(),one,UUID.randomUUID()));assertThat(firstLocked.await(10,TimeUnit.SECONDS)).isTrue();
   var b=pool.submit(()->upload(c.id(),one,UUID.randomUUID()));assertThat(secondAttempted.await(10,TimeUnit.SECONDS)).isTrue();
   assertThatThrownBy(()->b.get(200,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
   release.countDown();assertThat(a.get(20,TimeUnit.SECONDS)).isEqualTo(201);assertThat(b.get(20,TimeUnit.SECONDS)).isEqualTo(409);
   assertThat(jdbc.queryForObject("select count(*) from claim_document where claim_case_id=?",Long.class,c.id())).isEqualTo(20);
  } finally {release.countDown();pool.shutdownNow();pool.awaitTermination(5,TimeUnit.SECONDS);}
 }
	private Fixture claim(Account owner,String status) throws Exception {
		int assignment=++sequence; long worker=owner.id()+10000L;
		var links=jdbc.queryForList("select id from platform_link where member_id=? and revoked_at is null",Long.class,owner.id());
		long linkId=links.isEmpty()?insert("insert into platform_link (member_id,platform_worker_id,consent_version,consented_at) values (?,?,'farm-platform-v1','2026-11-01 00:00:00')",owner.id(),worker):links.getFirst();
		var contracts=jdbc.queryForList("select id from insurance_contract where member_id=? and product_version_id=? order by id",Long.class,owner.id(),versionId);
		long contractId=contracts.isEmpty()?insert("insert into insurance_contract (member_id,product_version_id,accepted_at,coverage_from,coverage_to,status) values (?,?,'2026-11-01 00:00:00','2026-11-01 00:00:00','2027-02-01 00:00:00','ACTIVE')",owner.id(),versionId):contracts.getFirst();
		ObjectNode work=json.createObjectNode().put("assignmentId",assignment).put("workerId",worker)
			.put("confirmedAt","2026-11-20T09:00:00+09:00").put("agreedWorkDate","2026-11-25").put("agreedTimeZone","GMT+9")
			.put("agreedWorkLocation","약정 당시 농장").put("agreedCropCode","CABBAGE").put("agreedWorkTypeCode","HARVEST")
			.put("agreedStartAt","2026-11-25T08:00:00+09:00").put("agreedEndAt","2026-11-25T17:00:00+09:00")
			.put("agreedDailyWage",120000).put("agreedLatitude",37.123456).put("agreedLongitude",127.654321);
		work.putNull("agreedBreakStartAt").putNull("agreedBreakEndAt"); String snapshot=json.writeValueAsString(work);
		long eventId=insert("""
			insert into platform_work_event (platform_link_id,source_change_id,source_version,platform_assignment_id,event_type,reason_code,reason_detail,occurred_at,source_updated_at,received_at,intake_next_attempt_at,source_payload,work_snapshot)
			values (?,?,'1',?,'CANCELLED','WEATHER','기상 사유 취소','2026-11-24 00:00:00','2026-11-24 00:00:00','2026-11-28 03:00:00','2026-11-28 03:00:00','{"weatherReasonCode":"RAIN"}',?)
			""",linkId,assignment+100000L,assignment,snapshot);
		var saved=claims.saveAndFlush(new ClaimCase(contractId,assignment,eventId,snapshot,LocalDateTime.ofInstant(NOW,ZoneOffset.UTC)));
		if(!status.equals("REVIEWING")) jdbc.update("update claim_case set status=? where id=?",status,saved.getId());
		history.saveAndFlush(new ClaimHistory(saved.getId(),LocalDateTime.ofInstant(NOW,ZoneOffset.UTC)));
		return new Fixture(saved.getId(),contractId,eventId,linkId,snapshot);
	}
	private Account account(String name,boolean admin) throws Exception {
		String login="admin-claim-"+UUID.randomUUID();
		long id=number(mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("loginId",login,"name",name,"password",PASSWORD))))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),"$.id");
		if(admin) jdbc.update("update member set role='ADMIN' where id=?",id);
		var session=(MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(login, PASSWORD)))
			.andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
		return new Account(id,session);
	}
	private long insert(String sql,Object... values) {
		var key=new GeneratedKeyHolder();
		jdbc.update(connection -> { var statement=connection.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS); for(int n=0;n<values.length;n++) statement.setObject(n+1,values[n]); return statement; },key);
		return key.getKey().longValue();
	}
	private static long number(String json,String path) { return ((Number)JsonPath.read(json,path)).longValue(); }
	private record Account(long id,MockHttpSession session) {}
	private record Fixture(long id,long contractId,long eventId,long linkId,String snapshot) {}
}
