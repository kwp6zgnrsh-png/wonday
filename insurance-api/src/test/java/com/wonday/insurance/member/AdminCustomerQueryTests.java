package com.wonday.insurance.member;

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
class AdminCustomerQueryTests {
	private static final String ROOT="/api/admin/customers";
	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper json;
	@MockitoBean Clock clock;
	private Account admin,one,two;
	private long version;

	@BeforeEach void prepare() throws Exception {
		for(String table:List.of("claim_history","claim_case","platform_work_event","platform_work_cursor","insurance_contract","platform_link","product_version","insurance_product","member")) jdbc.update("delete from "+table);
		when(clock.instant()).thenReturn(Instant.parse("2026-11-30T09:00:00Z"));
		admin=account("관리자",true); one=account("고객 A",false); two=account("외국인 고객 B",false);
		jdbc.update("update member set nationality_type='FOREIGN',identity_type='FOREIGN_REGISTRATION_NUMBER',phone='010-1234-5678',identity_number_ciphertext='must-not-be-returned' where id=?",two.id());
		long product=insert("insert into insurance_product (product_code,name,description,status) values ('CUSTOMER','기상 보험','설명','ACTIVE')");
		version=insert("""
			insert into product_version (product_id,version_no,sales_start_at,terms_text,premium_terms,eligible_work_groups_json,station_selection_rule,window_rule,index_rules_json,payout_rules_json)
			values (?,1,'2026-01-01 00:00:00','약관','{}','[]','{}','{}','{}','{}')
			""",product);
	}
	@Test void workersOnlyNameAndIdSearchWithLiteralWildcardsAndKeysetPages() throws Exception {
		String first=body(ROOT+"?limit=1");
		assertThat(number(first,"$.items[0].id")).isEqualTo(two.id()); assertThat(JsonPath.<Boolean>read(first,"$.hasMore")).isTrue();
		mvc.perform(get(ROOT).session(admin.session()).param("beforeId",Long.toString(two.id())).param("limit","1"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(one.id())).andExpect(jsonPath("$.hasMore").value(false)).andExpect(jsonPath("$.nextBeforeId").isEmpty());
		mvc.perform(get(ROOT).session(admin.session()).param("name","고객")).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
		mvc.perform(get(ROOT).session(admin.session()).param("name","고객").param("memberId",Long.toString(one.id())))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.items[0].id").value(one.id()));
		for(String literal:List.of("%","_","관리자")) mvc.perform(get(ROOT).session(admin.session()).param("name",literal)).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
		mvc.perform(get(ROOT).session(admin.session()).param("name"," ")).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2));
	}
	@Test void maskedProfileAndUnlinkedStateDoNotRevealIdentityOrCreateAnything() throws Exception {
		var before=jdbc.queryForList("select * from member order by id");
		String response=body(ROOT+"/"+two.id());
		assertThat(JsonPath.<String>read(response,"$.customer.phoneMasked")).isEqualTo("***-****-5678");
		assertThat(JsonPath.<String>read(response,"$.customer.nationalityType")).isEqualTo("FOREIGN");
		assertThat(JsonPath.<Boolean>read(response,"$.platformLink.linked")).isFalse();
		assertThat(JsonPath.<Boolean>read(response,"$.platformLink.consentRequired")).isTrue();
		assertThat(response+body(ROOT)).doesNotContain("must-not-be-returned","010-1234-5678","identityNumber","identity_number","passwordHash","loginId");
		assertThat(jdbc.queryForList("select * from member order by id")).isEqualTo(before);
		assertThat(jdbc.queryForObject("select count(*) from platform_link",Long.class)).isZero();
		assertThat(jdbc.queryForObject("select count(*) from insurance_contract",Long.class)).isZero();
		jdbc.update("update member set nationality_type=null,phone=null where id=?",one.id());
		mvc.perform(get(ROOT+"/"+one.id()).session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$.customer.nationalityType").isEmpty()).andExpect(jsonPath("$.customer.phoneMasked").isEmpty());
	}
	@Test void linkStateUsesCurrentConsentAndDoesNotExposeExternalWorkerId() throws Exception {
		long id=insert("insert into platform_link (member_id,platform_worker_id,consent_version,consented_at) values (?,999,'farm-platform-v1','2026-11-29 01:00:00')",one.id());
		mvc.perform(get(ROOT+"/"+one.id()).session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$.platformLink.linked").value(true))
			.andExpect(jsonPath("$.platformLink.consentRequired").value(false)).andExpect(jsonPath("$.platformLink.consentedAt").value("2026-11-29T10:00:00+09:00"));
		jdbc.update("update platform_link set consent_version='old' where id=?",id);
		mvc.perform(get(ROOT+"/"+one.id()).session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$.platformLink.linked").value(true)).andExpect(jsonPath("$.platformLink.consentRequired").value(true));
		assertThat(body(ROOT+"/"+one.id())).doesNotContain("workerId","999");
		jdbc.update("update platform_link set revoked_at='2026-11-30 00:00:00' where id=?",id);
		mvc.perform(get(ROOT+"/"+one.id()).session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$.platformLink.linked").value(false)).andExpect(jsonPath("$.platformLink.consentVersion").isEmpty());
	}
	@Test void contractPagesAreCustomerScopedAndDeriveStatusWithoutRewritingDatabase() throws Exception {
		long expired=contract(one,"2026-10-01","2026-11-30 09:00:00","ACTIVE");
		long pending=contract(one,"2026-12-01","2027-01-01","ACTIVE");
		long active=contract(one,"2026-11-01","2027-01-01","ACTIVE");
		long cancelled=contract(one,"2026-11-01","2027-01-01","CANCELLED");
		contract(two,"2026-11-01","2027-01-01","ACTIVE");
		var before=jdbc.queryForList("select * from insurance_contract order by id");
		mvc.perform(get(ROOT+"/"+one.id()+"/contracts").session(admin.session()).param("limit","2"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(cancelled)).andExpect(jsonPath("$.items[0].status").value("CANCELLED"))
			.andExpect(jsonPath("$.items[1].id").value(active)).andExpect(jsonPath("$.items[1].status").value("ACTIVE")).andExpect(jsonPath("$.nextBeforeId").value(active));
		mvc.perform(get(ROOT+"/"+one.id()+"/contracts").session(admin.session()).param("beforeId",Long.toString(active)).param("limit","2"))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(pending)).andExpect(jsonPath("$.items[0].status").value("PENDING"))
			.andExpect(jsonPath("$.items[1].id").value(expired)).andExpect(jsonPath("$.items[1].status").value("EXPIRED"))
			.andExpect(jsonPath("$.items[1].coverageTo").value("2026-11-30T18:00:00+09:00")).andExpect(jsonPath("$.hasMore").value(false));
		assertThat(jdbc.queryForList("select * from insurance_contract order by id")).isEqualTo(before);
		mvc.perform(get(ROOT+"/"+two.id()+"/contracts").session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1));
	}
	@Test void authenticatedAdminsOnlyAndDatabaseRoleIsRechecked() throws Exception {
		for(String path:paths()) {
			mvc.perform(get(path)).andExpect(status().isUnauthorized()); mvc.perform(get(path).session(one.session())).andExpect(status().isForbidden());
		}
		jdbc.update("update member set role='WORKER' where id=?",admin.id());
		for(String path:paths()) mvc.perform(get(path).session(admin.session())).andExpect(status().isForbidden());
	}
	@Test void missingAndAdminTargetsReturn404AndMutationRoutesRemainBlocked() throws Exception {
		for(long target:List.of(admin.id(),Long.MAX_VALUE)) for(String suffix:List.of("","/contracts"))
			mvc.perform(get(ROOT+"/"+target+suffix).session(admin.session())).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CUSTOMER_NOT_FOUND"));
		for(String path:paths()) mvc.perform(post(path).session(admin.session()).with(csrf())).andExpect(status().isForbidden());
	}
	@ParameterizedTest @ValueSource(strings={"0","-1","abc","9223372036854775808"})
	void numericQueryErrorsUseFixedCode(String input) throws Exception {
		for(String parameter:List.of("memberId","beforeId","limit")) mvc.perform(get(ROOT).session(admin.session()).param(parameter,input))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CUSTOMER_QUERY"));
		for(String parameter:List.of("beforeId","limit")) mvc.perform(get(ROOT+"/"+one.id()+"/contracts").session(admin.session()).param(parameter,input))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CUSTOMER_QUERY"));
	}
	@ParameterizedTest @ValueSource(strings={"0","-1","abc","9223372036854775808"})
	void badCustomerIdsHaveFixedCode(String input) throws Exception {
		for(String suffix:List.of("","/contracts")) mvc.perform(get(ROOT+"/"+input+suffix).session(admin.session()))
			.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CUSTOMER_ID"));
	}
	@Test void overlongNamesAndPageLimitsAreRejectedAndEmptyContractsAreExplicit() throws Exception {
		mvc.perform(get(ROOT).session(admin.session()).param("name","a".repeat(101))).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_CUSTOMER_QUERY"));
		mvc.perform(get(ROOT).session(admin.session()).param("limit","101")).andExpect(status().isBadRequest());
		mvc.perform(get(ROOT+"/"+one.id()+"/contracts").session(admin.session())).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
	}
	private List<String> paths() { return List.of(ROOT,ROOT+"/"+one.id(),ROOT+"/"+one.id()+"/contracts"); }
	private String body(String path) throws Exception { return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path).session(admin.session())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString(); }
	private long contract(Account owner,String from,String to,String status) { return insert("insert into insurance_contract (member_id,product_version_id,accepted_at,coverage_from,coverage_to,status) values (?,?,'2026-10-01',?,?,?)",owner.id(),version,from,to,status); }
	private Account account(String name,boolean isAdmin) throws Exception {
		String login="customer-"+UUID.randomUUID();
		long id=number(mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(Map.of("loginId",login,"name",name,"password","test-password"))))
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
