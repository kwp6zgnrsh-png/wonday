package com.wonday.insurance.member;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(properties="spring.datasource.url=jdbc:mysql://${MYSQL_HOST:127.0.0.1}:${MYSQL_PORT:3306}/insurance_test_ars_${random.uuid}?createDatabaseIfNotExist=true")
@AutoConfigureMockMvc
class AdminSessionApiTests {
	static final String PATH="/api/auth/admin-login", PASSWORD="Admin-test-password";
	static String hash;
	@Autowired MockMvc mvc;
	@Autowired JdbcTemplate jdbc;
	@Autowired PasswordEncoder encoder;
	@Autowired ObjectMapper json;
	@BeforeEach void prepare() {
		assertThat(jdbc.queryForObject("select database()",String.class)).startsWith("insurance_test_ars_");
		if(hash==null)hash=encoder.encode(PASSWORD);
	}
	@Test void actualAdminPasswordAuthenticationRotatesSessionAndCanReadNewUninsuredWorkers() throws Exception {
		String login=account("ADMIN");var csrf=csrf(null);String before=csrf.session().getId();
		String body=mvc.perform(csrf.attach(post(PATH)).contentType(MediaType.APPLICATION_JSON).content(credentials(login,PASSWORD)))
			.andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.role").value("ADMIN"))
			.andReturn().getResponse().getContentAsString();
		assertThat(body).doesNotContain(PASSWORD,hash,"password","loginId");assertThat(csrf.session().getId()).isNotEqualTo(before);
		var context=(SecurityContext)csrf.session().getAttribute("SPRING_SECURITY_CONTEXT");
		assertThat(((MemberPrincipal)context.getAuthentication().getPrincipal()).getPassword()).isNull();
		mvc.perform(get("/api/auth/me").session(csrf.session())).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
		// 로그인 시 회전한 이전 CSRF로는 새 인증 작업을 수행하지 못한다.
		mvc.perform(csrf.attach(post(PATH)).contentType(MediaType.APPLICATION_JSON).content(credentials(login,PASSWORD))).andExpect(status().isForbidden());
		var fresh=csrf(csrf.session());String worker="new-worker-"+UUID.randomUUID();
		String response=mvc.perform(fresh.attach(post("/api/auth/signup")).contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(java.util.Map.of("loginId",worker,"name","보험 미가입 신규 회원","password",PASSWORD))))
			.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		long id=((Number)JsonPath.read(response,"$.id")).longValue();
		assertThat(jdbc.queryForObject("select count(*) from insurance_contract where member_id=?",Long.class,id)).isZero();
		mvc.perform(get("/api/admin/customers").session(fresh.session()).param("memberId",String.valueOf(id)))
			.andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(id)).andExpect(jsonPath("$.items[0].name").value("보험 미가입 신규 회원"));
	}
	@Test void wrongPasswordUnknownUserWorkerAndDemoHaveTheSameFailureAndNeverGainAdmin() throws Exception {
		String admin=account("ADMIN"),worker=account("WORKER"),demo=account("DEMO_ADMIN");
		long count=jdbc.queryForObject("select count(*) from member",Long.class);
		for(String login:new String[]{admin,"unknown-"+UUID.randomUUID(),worker,demo}) {
			var csrf=csrf(null);String password=login.equals(admin)?"wrong-password":PASSWORD;
			String body=mvc.perform(csrf.attach(post(PATH)).contentType(MediaType.APPLICATION_JSON).content(credentials(login,password)))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("ADMIN_LOGIN_FAILED")).andReturn().getResponse().getContentAsString();
			assertThat(body).doesNotContain(login,PASSWORD,hash);assertThat(csrf.session().getAttribute("SPRING_SECURITY_CONTEXT")).isNull();
		}
		assertThat(jdbc.queryForObject("select role from member where login_id=?",String.class,worker)).isEqualTo("WORKER");
		assertThat(jdbc.queryForObject("select count(*) from member",Long.class)).isEqualTo(count);
	}
	@Test void validWorkerCannotForgeAdminAndItsExistingSessionIsPreserved() throws Exception {
		String worker=account("WORKER");var anonymous=csrf(null);
		mvc.perform(anonymous.attach(post("/api/auth/login")).contentType(MediaType.APPLICATION_FORM_URLENCODED).formField("loginId",worker).formField("password",PASSWORD))
			.andExpect(status().isNoContent());
		var current=csrf(anonymous.session());
		mvc.perform(current.attach(post(PATH)).contentType(MediaType.APPLICATION_JSON)
			.content(json.writeValueAsString(java.util.Map.of("loginId",worker,"password",PASSWORD,"role","ADMIN"))))
			.andExpect(status().isUnauthorized());
		mvc.perform(get("/api/auth/me").session(current.session())).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("WORKER"));
		mvc.perform(get("/api/admin/customers").session(current.session())).andExpect(status().isForbidden());
	}
	@Test void failedAccountSwitchDoesNotReplaceAnExistingAdminSession() throws Exception {
		String admin=account("ADMIN");var anonymous=csrf(null);
		mvc.perform(anonymous.attach(post(PATH)).contentType(MediaType.APPLICATION_JSON).content(credentials(admin,PASSWORD))).andExpect(status().isOk());
		long id=jdbc.queryForObject("select id from member where login_id=?",Long.class,admin);
		var current=csrf(anonymous.session());
		mvc.perform(current.attach(post(PATH)).contentType(MediaType.APPLICATION_JSON).content(credentials(admin,"wrong-password"))).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/auth/me").session(current.session())).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));
	}
	@Test void csrfIsRequiredAndMalformedOrOversizedCredentialsDoNotCreateSessions() throws Exception {
		String admin=account("ADMIN");
		mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(credentials(admin,PASSWORD))).andExpect(status().isForbidden());
		for(String payload:new String[]{"{}","{",credentials(admin,"가".repeat(25)),credentials("x".repeat(101),PASSWORD)}) {
			var csrf=csrf(null);String body=mvc.perform(csrf.attach(post(PATH)).contentType(MediaType.APPLICATION_JSON).content(payload))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_ADMIN_LOGIN")).andReturn().getResponse().getContentAsString();
			assertThat(body).doesNotContain(PASSWORD,hash);assertThat(csrf.session().getAttribute("SPRING_SECURITY_CONTEXT")).isNull();
		}
		var csrf=csrf(null);mvc.perform(csrf.attach(post(PATH).queryParam("loginId",admin)).contentType(MediaType.APPLICATION_JSON).content(credentials(admin,PASSWORD)))
			.andExpect(status().isBadRequest());
	}
	@Test void databaseRoleChangeBlocksOperationalReadsAndExistingCsrfLogoutInvalidatesSession() throws Exception {
		String admin=account("ADMIN");var anonymous=csrf(null);
		mvc.perform(anonymous.attach(post(PATH)).contentType(MediaType.APPLICATION_JSON).content(credentials(admin,PASSWORD))).andExpect(status().isOk());
		jdbc.update("update member set role='WORKER' where login_id=?",admin);
		mvc.perform(get("/api/admin/customers").session(anonymous.session())).andExpect(status().isForbidden());
		var fresh=csrf(anonymous.session());mvc.perform(fresh.attach(post("/api/auth/logout"))).andExpect(status().isNoContent());
		assertThat(fresh.session().isInvalid()).isTrue();mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
	}
	private String account(String role) {
		String login="access-test-"+UUID.randomUUID();
		jdbc.update("insert into member(login_id,password_hash,name,role,nationality_type) values (?,?,'접속 테스트',?,'DOMESTIC')",login,hash,role);return login;
	}
	private String credentials(String login,String password){return json.writeValueAsString(java.util.Map.of("loginId",login,"password",password));}
	private Csrf csrf(MockHttpSession session) throws Exception {
		var request=get("/api/auth/csrf");if(session!=null)request.session(session);
		var result=mvc.perform(request).andExpect(status().isOk()).andReturn();
		return new Csrf((MockHttpSession)result.getRequest().getSession(false),JsonPath.read(result.getResponse().getContentAsString(),"$.token"));
	}
	record Csrf(MockHttpSession session,String token) {
		MockHttpServletRequestBuilder attach(MockHttpServletRequestBuilder request){
			// 브라우저가 이전 요청에서 받은 유효한 세션 ID를 보내는 조건을 재현한다.
			session.setNew(false);
			return request.session(session).with(http -> {http.setRequestedSessionId(session.getId());http.setRequestedSessionIdValid(true);return http;}).header("X-CSRF-TOKEN",token);
		}
	}
}
