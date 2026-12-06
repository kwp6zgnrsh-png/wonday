package com.wonday.insurance.contract;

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
class AdminContractQueryTests {
	private static final String ROOT="/api/admin/contracts";
	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper json;
	@MockitoBean Clock clock;
	private Account admin,one,two;
	private long product,version;
	private int assignment;
	@BeforeEach void prepare() throws Exception {
		for(String table:List.of("claim_history","claim_case","platform_work_event","platform_work_cursor","insurance_contract","platform_link","product_version","insurance_product","member")) jdbc.update("delete from "+table);
		when(clock.instant()).thenReturn(Instant.parse("2026-12-01T09:00:00Z"));
		admin=account("관리자",true); one=account("계약 고객 A",false); two=account("계약 고객 B",false); assignment=7000;
		product=insert("insert into insurance_product (product_code,name,description,status) values ('ADMIN-CONTRACT','기상 보험','설명','ACTIVE')");
		version=version(1,"가입 당시 약관");
	}
	@Test void allContractsAreListedWithoutClaimsWithLiteralNameAndIdFiltersAndKeysetPages() throws Exception {
		long a=contract(one,"2026-11-01","2027-01-01","ACTIVE"), b=contract(two,"2026-11-01","2027-01-01","ACTIVE"), c=contract(one,"2026-11-01","2027-01-01","ACTIVE");
		mvc.perform(get(ROOT).session(admin.session()).param("limit","2")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
			.andExpect(jsonPath("$.items[0].id").value(c)).andExpect(jsonPath("$.items[1].id").value(b)).andExpect(jsonPath("$.nextBeforeId").value(b));
		mvc.perform(get(ROOT).session(admin.session()).param("limit","2").param("beforeId",Long.toString(b)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(a)).andExpect(jsonPath("$.hasMore").value(false));
		mvc.perform(get(ROOT).session(admin.session()).param("name","고객 A").param("memberId",Long.toString(one.id())).param("contractId",Long.toString(c)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].id").value(c));
		mvc.perform(get(ROOT).session(admin.session()).param("memberId",Long.toString(two.id())).param("contractId",Long.toString(c)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
		for(String literal:List.of("%","_")) mvc.perform(get(ROOT).session(admin.session()).param("name",literal)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
	}
	@Test void statusFiltersMatchResponseAtStartAndEndBoundariesWithoutChangingStoredStatus() throws Exception {
		long expired=contract(one,"2026-11-01","2026-12-01 09:00:00","ACTIVE");
		long active=contract(one,"2026-12-01 09:00:00","2027-01-01","ACTIVE");
		long pending=contract(one,"2026-12-01 09:00:01","2027-01-01","ACTIVE");
		long cancelled=contract(two,"2026-11-01","2027-01-01","CANCELLED");
		var before=jdbc.queryForList("select * from insurance_contract order by id");
		var expected=Map.of("EXPIRED",expired,"ACTIVE",active,"PENDING",pending,"CANCELLED",cancelled);
		for(var entry:expected.entrySet()) {
			mvc.perform(get(ROOT).session(admin.session()).param("status",entry.getKey())).andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].id").value(entry.getValue())).andExpect(jsonPath("$.items[0].status").value(entry.getKey()));
			mvc.perform(get(ROOT+"/"+entry.getValue()).session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$.contract.status").value(entry.getKey()));
		}
		mvc.perform(get(ROOT).session(admin.session()).param("status","FUTURE_STATUS")).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
		assertThat(jdbc.queryForList("select * from insurance_contract order by id")).isEqualTo(before);
	}
	@Test void detailReadsAcceptedVersionAndGmt9TimesAndNeverReadsPrivateMemberColumns() throws Exception {
		long id=contract(one,"2026-11-01","2027-01-01","ACTIVE"); version(2,"새 버전 약관");
		jdbc.update("update member set phone='01012345678',nationality_type='FOREIGN',identity_type='FOREIGN_REGISTRATION_NUMBER',identity_number_ciphertext='private-identity' where id=?",one.id());
		String response=body(ROOT+"/"+id);
		assertThat(JsonPath.<String>read(response,"$.termsText")).isEqualTo("가입 당시 약관");
		assertThat(number(response,"$.contract.productVersionNo")).isEqualTo(1);
		assertThat(JsonPath.<String>read(response,"$.contract.coverageFrom")).isEqualTo("2026-11-01T09:00:00+09:00");
		assertThat(response+body(ROOT)).doesNotContain("새 버전 약관","private-identity","01012345678","identityNumber","passwordHash","loginId","phone");
	}
	@Test void contractClaimFilterDoesNotMixAnotherContractOfTheSameMemberOrAnotherMember() throws Exception {
		long a=contract(one,"2026-11-01","2027-01-01","ACTIVE"), b=contract(one,"2026-11-01","2027-01-01","ACTIVE"), c=contract(two,"2026-11-01","2027-01-01","ACTIVE");
		long ca=claim(one,a), cb=claim(one,b); claim(two,c);
		mvc.perform(get("/api/admin/claims").session(admin.session()).param("contractId",Long.toString(a)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].id").value(ca));
		mvc.perform(get("/api/admin/claims").session(admin.session()).param("contractId",Long.toString(b)).param("memberId",Long.toString(one.id())))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(cb));
		mvc.perform(get("/api/admin/claims").session(admin.session()).param("contractId",Long.toString(a)).param("memberId",Long.toString(two.id())))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
		mvc.perform(get("/api/admin/claims").session(admin.session()).param("limit","1").param("memberId",Long.toString(one.id())))
			.andExpect(status().isOk()).andExpect(jsonPath("$.hasMore").value(true));
	}
	@Test void accessIsAdminOnlyAndCurrentDatabaseRoleIsRechecked() throws Exception {
		long id=contract(one,"2026-11-01","2027-01-01","ACTIVE");
		for(String path:List.of(ROOT,ROOT+"/"+id)) { mvc.perform(get(path)).andExpect(status().isUnauthorized()); mvc.perform(get(path).session(one.session())).andExpect(status().isForbidden()); }
		jdbc.update("update member set role='WORKER' where id=?",admin.id());
		for(String path:List.of(ROOT,ROOT+"/"+id)) mvc.perform(get(path).session(admin.session())).andExpect(status().isForbidden());
	}
	@Test void readsDoNotMutateRowsAndMissingContractsAndMutationsAreHandledExplicitly() throws Exception {
		long id=contract(one,"2026-11-01","2027-01-01","ACTIVE"); var before=jdbc.queryForList("select * from insurance_contract order by id");
		body(ROOT); body(ROOT+"/"+id);
		assertThat(jdbc.queryForList("select * from insurance_contract order by id")).isEqualTo(before);
		mvc.perform(get(ROOT+"/"+Long.MAX_VALUE).session(admin.session())).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CONTRACT_NOT_FOUND"));
		for(String path:List.of(ROOT,ROOT+"/"+id,ROOT+"/"+id+"/cancel")) mvc.perform(post(path).session(admin.session()).with(csrf())).andExpect(status().isForbidden());
	}
	@ParameterizedTest @ValueSource(strings={"0","-1","abc","9223372036854775808"})
	void malformedNumericFiltersUseFixedErrorCode(String input) throws Exception {
		for(String field:List.of("memberId","contractId","beforeId","limit")) mvc.perform(get(ROOT).session(admin.session()).param(field,input))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTRACT_QUERY"));
		mvc.perform(get("/api/admin/claims").session(admin.session()).param("contractId",input)).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CLAIM_QUERY"));
	}
	@ParameterizedTest @ValueSource(strings={"0","-1","abc","9223372036854775808"})
	void malformedPathIdsUseFixedErrorCode(String input) throws Exception {
		mvc.perform(get(ROOT+"/"+input).session(admin.session())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTRACT_ID"));
	}
	@Test void nameStatusAndLimitValidationAndEmptyResult() throws Exception {
		for(var query:List.of(Map.entry("name","a".repeat(101)),Map.entry("status","bad-status"),Map.entry("limit","101")))
			mvc.perform(get(ROOT).session(admin.session()).param(query.getKey(),query.getValue())).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CONTRACT_QUERY"));
		mvc.perform(get(ROOT).session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0)).andExpect(jsonPath("$.nextBeforeId").isEmpty());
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
