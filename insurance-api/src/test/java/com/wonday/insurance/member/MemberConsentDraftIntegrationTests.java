package com.wonday.insurance.member;

import static com.wonday.insurance.support.InsuranceAuthClient.jsonCredentials;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
@SpringBootTest
@AutoConfigureMockMvc
class MemberConsentDraftIntegrationTests {
 @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
 @Test void incompleteOrUnsupportedDraftRejectsSignupBeforeCreatingMember() throws Exception {
  String login="draft-"+UUID.randomUUID();
  for(var draft:List.of(Map.of("version",MemberConsentDraftService.VERSION,"enabled",true,"items",Map.of("1-0",true)),Map.of("version","not-approved","enabled",true,"items",Map.of("1-0",true,"2-0",true,"3-0",true)),Map.of("version","farm-platform-v2-draft","enabled",true,"items",Map.of("1-0",true,"2-0",true,"3-0",true)))) {
   mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("loginId",login,"name","초안 확인","password","password123","platformConsentDraft",draft)))).andExpect(status().isBadRequest());
  }
  assertThat(jdbc.queryForObject("select count(*) from member where login_id=?",Long.class,login)).isZero();
 }
 @Test void optionalChoicesAreStoredSeparatelyAndDoNotCreateAPlatformLink() throws Exception {
  for(String version:List.of("farm-platform-v3-draft", "farm-platform-v4-draft")) for(boolean optional:List.of(false,true)) {
   String login="draft-"+UUID.randomUUID();
   var items=Map.of("1-0",true,"2-0",true,"3-0",true,"5-0",optional,"5-1",!optional);
   mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("loginId",login,"name","초안 확인","password","password123","platformConsentDraft",Map.of("version",version,"enabled",true,"items",items))))).andExpect(status().isCreated());
   var session=(MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(login, "password123"))).andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
   mvc.perform(get("/api/member/consent-draft").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(version)).andExpect(jsonPath("$.items['5-0']").value(optional)).andExpect(jsonPath("$.items['5-1']").value(!optional));
   long id=jdbc.queryForObject("select id from member where login_id=?",Long.class,login);
   assertThat(jdbc.queryForObject("select count(*) from platform_link where member_id=?",Long.class,id)).isZero();
  }
 }
 @Test void preRevisionRecordIsReturnedWithItsOriginalVersionAndChoices() throws Exception {
  String login="legacy-draft-"+UUID.randomUUID();
  mvc.perform(post("/api/auth/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
   .content(json.writeValueAsString(Map.of("loginId",login,"name","기존 초안","password","password123")))).andExpect(status().isCreated());
  long id=jdbc.queryForObject("select id from member where login_id=?",Long.class,login);
  String choices=json.writeValueAsString(Map.of("1-0",true,"2-0",true,"3-0",true,"5-0",false,"5-1",true));
  jdbc.update("INSERT INTO member_consent_draft(member_id,draft_version,choices_json) VALUES (?,?,?)",id,"farm-platform-v2-draft",choices);
  var session=(MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(jsonCredentials(login, "password123"))).andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
  mvc.perform(get("/api/member/consent-draft").session(session)).andExpect(status().isOk())
   .andExpect(jsonPath("$.version").value("farm-platform-v2-draft"))
   .andExpect(jsonPath("$.items['5-0']").value(false)).andExpect(jsonPath("$.items['5-1']").value(true));
  assertThat(jdbc.queryForObject("select draft_version from member_consent_draft where member_id=?",String.class,id)).isEqualTo("farm-platform-v2-draft");
 }
}
