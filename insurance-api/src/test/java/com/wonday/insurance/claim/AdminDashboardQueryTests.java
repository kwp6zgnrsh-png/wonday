package com.wonday.insurance.claim;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties={"insurance.farm.base-url=http://127.0.0.1:1","insurance.farm.polling.enabled=false"})
@AutoConfigureMockMvc
class AdminDashboardQueryTests {
	private static final String ROOT="/api/admin/dashboard";
	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper json;
	@MockitoBean Clock clock;
	private Account admin,one,two;
	private long product,version;
	private int assignment;
	@BeforeEach void prepare() throws Exception {
		for(String table:List.of("claim_history","claim_case","platform_work_event","platform_work_cursor","insurance_contract","platform_link","product_version","insurance_product","member")) jdbc.update("delete from "+table);
		when(clock.instant()).thenReturn(Instant.parse("2026-12-01T03:00:00Z"));
		admin=account("관리자",true); one=account("계약 고객 A",false); two=account("계약 고객 B",false); assignment=7000;
		product=insert("insert into insurance_product (product_code,name,description,status) values ('ADMIN-CONTRACT','기상 보험','설명','ACTIVE')");
		version=version(1,"가입 당시 약관");
	}

	@Test void totalsUseAllRowsRatherThanOnlyRecentTenAndExcludeAdminCustomers() throws Exception {
		long a=contract(one,"2026-11-01","2027-01-01","ACTIVE"), b=contract(two,"2026-12-02","2027-01-01","ACTIVE");
		for(int n=0;n<13;n++) claim(one,a);
		String result=body(ROOT);
		assertThat(number(result,"$.customerCount")).isEqualTo(2);
		assertThat(number(result,"$.contracts.total")).isEqualTo(2);
		assertThat(number(result,"$.claims.total")).isEqualTo(13);
		assertThat(JsonPath.<List<?>>read(result,"$.recentClaims")).hasSize(10);
		assertThat(JsonPath.<List<?>>read(result,"$.dailyClaims")).hasSize(7);
		var expected=jdbc.queryForList("select id from claim_case order by id desc limit 10",Long.class);
		List<Number> actual=JsonPath.read(result,"$.recentClaims[*].id");
		assertThat(actual.stream().map(Number::longValue).toList()).isEqualTo(expected);
		assertThat(JsonPath.<String>read(result,"$.timezone")).isEqualTo("GMT+9");
		assertThat(JsonPath.<String>read(result,"$.generatedAt")).isEqualTo("2026-12-01T12:00:00+09:00");
	}
	@Test void contractStatesUseTheSameStartEndBoundariesAsContractLists() throws Exception {
		contract(one,"2026-11-01","2026-12-01 03:00:00","ACTIVE");
		contract(one,"2026-12-01 03:00:00","2027-01-01","ACTIVE");
		contract(one,"2026-12-01 03:00:01","2027-01-01","ACTIVE");
		contract(two,"2026-11-01","2027-01-01","CANCELLED");
		String result=body(ROOT);
		assertThat(number(result,"$.contracts.total")).isEqualTo(4);
		for(String state:List.of("ACTIVE","PENDING","EXPIRED","CANCELLED")) {
			List<Number> counts=JsonPath.read(result,"$.contracts.byStatus[?(@.status == '"+state+"')].count");
			assertThat(counts).hasSize(1); assertThat(counts.getFirst().longValue()).isEqualTo(1);
			mvc.perform(get("/api/admin/contracts").session(admin.session()).param("status",state)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
		}
	}
	@Test void dayBucketsUseGmt9WithInclusiveStartExclusiveEndAndZeroDays() throws Exception {
		long contract=contract(one,"2026-11-01","2027-01-01","ACTIVE");
		for(String opened:List.of("2026-11-24 14:59:59","2026-11-24 15:00:00","2026-11-30 14:59:59","2026-11-30 15:00:00","2026-12-01 15:00:00")) {
			long id=claim(one,contract); jdbc.update("update claim_case set opened_at=? where id=?",opened,id);
		}
		String result=body(ROOT+"?days=7");
		assertThat(JsonPath.<String>read(result,"$.fromDate")).isEqualTo("2026-11-25");
		assertThat(JsonPath.<String>read(result,"$.toDate")).isEqualTo("2026-12-01");
		List<Number> counts=JsonPath.read(result,"$.dailyClaims[*].count");
		assertThat(counts.stream().map(Number::longValue).toList()).containsExactly(1L,0L,0L,0L,0L,1L,1L);
		String longer=body(ROOT+"?days=14");
		assertThat(JsonPath.<String>read(longer,"$.fromDate")).isEqualTo("2026-11-18");
		assertThat(JsonPath.<List<?>>read(longer,"$.dailyClaims")).hasSize(14);
		List<Number> extended=JsonPath.read(longer,"$.dailyClaims[*].count");
		assertThat(extended.stream().mapToLong(Number::longValue).sum()).isEqualTo(4);
	}
	@Test void ownershipMismatchIsExcludedEverywhereButExpiredAndRevokedPastClaimsRemain() throws Exception {
		long a=contract(one,"2026-11-01","2026-11-29","ACTIVE"); long caseId=claim(one,a);
		jdbc.update("update platform_link set revoked_at='2026-11-30' where member_id=?",one.id());
		assertThat(number(body(ROOT),"$.claims.total")).isEqualTo(1);
		jdbc.update("update insurance_contract set member_id=? where id=?",two.id(),a);
		String result=body(ROOT);
		assertThat(number(result,"$.claims.total")).isZero();
		assertThat(JsonPath.<List<?>>read(result,"$.recentClaims")).isEmpty();
		List<Number> counts=JsonPath.read(result,"$.dailyClaims[*].count"); assertThat(counts.stream().mapToLong(Number::longValue).sum()).isZero();
	}
	@Test void unknownStoredClaimStatusIsCountedWithoutInventingAnApprovalDecision() throws Exception {
		long a=contract(one,"2026-11-01","2027-01-01","ACTIVE"); long caseId=claim(one,a);
		jdbc.update("update claim_case set status='NEEDS_REVIEW' where id=?",caseId);
		mvc.perform(get(ROOT).session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$.claims.byStatus[0].status").value("NEEDS_REVIEW"))
			.andExpect(jsonPath("$.claims.byStatus[0].count").value(1));
	}
	@Test void emptyDashboardHasExplicitZerosAndCompleteCalendarDates() throws Exception {
		jdbc.update("delete from member where id in (?,?)",one.id(),two.id());
		String result=body(ROOT);
		assertThat(number(result,"$.customerCount")).isZero(); assertThat(number(result,"$.contracts.total")).isZero(); assertThat(number(result,"$.claims.total")).isZero();
		assertThat(JsonPath.<List<?>>read(result,"$.contracts.byStatus")).isEmpty(); assertThat(JsonPath.<List<?>>read(result,"$.recentClaims")).isEmpty();
		assertThat(JsonPath.<List<?>>read(result,"$.dailyClaims")).hasSize(7);
	}
	@Test void adminSessionAndCurrentDatabaseRoleAreRequiredAndMutationIsBlocked() throws Exception {
		mvc.perform(get(ROOT)).andExpect(status().isUnauthorized()); mvc.perform(get(ROOT).session(one.session())).andExpect(status().isForbidden());
		mvc.perform(post(ROOT).session(admin.session()).with(csrf())).andExpect(status().isForbidden());
		jdbc.update("update member set role='WORKER' where id=?",admin.id()); mvc.perform(get(ROOT).session(admin.session())).andExpect(status().isForbidden());
	}
	@Test void queryPreservesRowsAndExcludesPrivateMemberAndSourceFields() throws Exception {
		long a=contract(one,"2026-11-01","2027-01-01","ACTIVE"); claim(one,a);
		jdbc.update("update member set phone='01012345678',nationality_type='FOREIGN',identity_type='FOREIGN_REGISTRATION_NUMBER',identity_number_ciphertext='private-ciphertext' where id=?",one.id());
		var before=jdbc.queryForList("select * from claim_case order by id"); var contracts=jdbc.queryForList("select * from insurance_contract order by id");
		String result=body(ROOT);
		assertThat(result).doesNotContain("private-ciphertext","01012345678","phone","identityNumber","passwordHash","loginId","workSnapshot","sourcePayload");
		assertThat(jdbc.queryForList("select * from claim_case order by id")).isEqualTo(before); assertThat(jdbc.queryForList("select * from insurance_contract order by id")).isEqualTo(contracts);
	}
	@ParameterizedTest @ValueSource(strings={"0","-1","abc","30","9223372036854775808"," 7 "})
	void invalidDaysUseFixedQueryError(String input) throws Exception {
		mvc.perform(get(ROOT).session(admin.session()).param("days",input)).andExpect(status().isBadRequest()).andExpect(header().string("Cache-Control","no-store"))
			.andExpect(jsonPath("$.code").value("INVALID_DASHBOARD_QUERY"));
	}
	private long version(int number,String terms) { return insert("insert into product_version (product_id,version_no,sales_start_at,terms_text,premium_terms,eligible_work_groups_json,station_selection_rule,window_rule,index_rules_json,payout_rules_json) values (?,?,'2026-01-01',?,'{}','[]','{}','{}','{}','{}')",product,number,terms); }
	private long contract(Account owner,String from,String to,String status) { return insert("insert into insurance_contract (member_id,product_version_id,accepted_at,coverage_from,coverage_to,status) values (?,?,'2026-10-01',?,?,?)",owner.id(),version,from,to,status); }
	private long claim(Account owner,long contract) {
		long link=jdbc.queryForList("select id from platform_link where member_id=? and revoked_at is null",Long.class,owner.id()).stream().findFirst()
			.orElseGet(() -> insert("insert into platform_link (member_id,platform_worker_id,consent_version,consented_at) values (?,?,'farm-platform-v1','2026-11-01')",owner.id(),owner.id()+10000));
		int work=++assignment;
		long event=insert("insert into platform_work_event (platform_link_id,source_change_id,source_version,platform_assignment_id,event_type,reason_code,occurred_at,source_updated_at,received_at,intake_next_attempt_at,work_snapshot) values (?,?,'1',?,'CANCELLED','WEATHER','2026-11-29','2026-11-29','2026-11-30','2026-11-30','{}')",link,work,work);
		return insert("insert into claim_case (contract_id,platform_assignment_id,trigger_event_id,opened_via,work_snapshot,status,opened_at,updated_at) values (?,?,?,'AUTO','{}','REVIEWING','2026-11-30','2026-11-30')",contract,work,event);
	}
	private String body(String path) throws Exception { return mvc.perform(get(path).session(admin.session())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString(); }
	private Account account(String name,boolean isAdmin) throws Exception {
		String login="admin-contract-"+UUID.randomUUID();
		long id=number(mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("loginId",login,"name",name,"password","test-password"))))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),"$.id");
		if(isAdmin) jdbc.update("update member set role='ADMIN' where id=?",id);
		var session=(MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(login, "test-password")))
			.andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
		return new Account(id,session);
	}
	private long insert(String sql,Object... values) {
		var key=new GeneratedKeyHolder(); jdbc.update(connection -> { var statement=connection.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS); for(int n=0;n<values.length;n++) statement.setObject(n+1,values[n]); return statement; },key); return key.getKey().longValue();
	}
	private static long number(String json,String path) { return ((Number)JsonPath.read(json,path)).longValue(); }
	private record Account(long id,MockHttpSession session) {}
}
