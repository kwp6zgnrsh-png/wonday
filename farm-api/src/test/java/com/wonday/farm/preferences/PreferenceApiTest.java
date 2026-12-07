package com.wonday.farm.preferences;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.MemberRole;
import java.time.*;
import java.util.*;
import java.util.stream.*;
import org.junit.jupiter.api.*;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
// 검증자 작성(2026-12-04). standalone MVC라 실제 Security·CSRF 필터는 실행하지 않는다.
class PreferenceApiTest{
 static final String URL="/api/me/job-preferences",BODY="{\"expectedVersion\":0,\"regions\":[\"41\"],\"cropCodes\":[\"FT1\"],\"workGroupIds\":[\"OPEN_FIELD_HARVEST\"]}";
 final PreferenceService service=mock(PreferenceService.class);
 final MockMvc mvc=MockMvcBuilders.standaloneSetup(new PreferenceApi(service)).setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
 final PreferenceService.View view=new PreferenceService.View(true,List.of("41"),List.of("FT1"),List.of("OPEN_FIELD_HARVEST"),1,OffsetDateTime.parse("2026-12-04T00:00:00Z"));
 @BeforeEach void setup(){login(5,MemberRole.WORKER);}
 @AfterEach void clear(){SecurityContextHolder.clearContext();}
 void login(long id,MemberRole role){var p=mock(FarmPrincipal.class);when(p.memberId()).thenReturn(id);when(p.role()).thenReturn(role);SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(p,null,List.of()));}
 MockHttpServletResponse send(String body)throws Exception{return mvc.perform(put(URL).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();}
 static String body(String version,String regions,String crops,String groups){return "{\"expectedVersion\":"+version+",\"regions\":"+regions+",\"cropCodes\":"+crops+",\"workGroupIds\":"+groups+"}";}
 void rejected(MockHttpServletResponse r,int status,String code,String as)throws Exception{assertThat(r.getStatus()).as(as).isEqualTo(status);assertThat(r.getContentAsString()).as(as).contains("\"code\":\""+code+"\"");assertThat(r.getHeader("Cache-Control")).as(as).isEqualTo("no-store");}

 @Test void getUsesSessionMemberAndNoStore()throws Exception{
  when(service.get(5)).thenReturn(new PreferenceService.View(false,List.of(),List.of(),List.of(),0,null));
  var r=mvc.perform(get(URL).param("memberId","9")).andReturn().getResponse();
  assertThat(r.getStatus()).isEqualTo(200);assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
  assertThat(r.getContentAsString()).contains("\"registered\":false").contains("\"version\":0").contains("\"regions\":[]").contains("\"updatedAt\":null");verify(service).get(5);verifyNoMoreInteractions(service);
 }
 @Test void putPassesOnlyTheThreeCategoriesAndVersion()throws Exception{
  when(service.put(eq(5L),any())).thenReturn(view);var r=send(BODY);
  assertThat(r.getStatus()).isEqualTo(200);assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");assertThat(r.getContentAsString()).contains("\"registered\":true").contains("\"cropCodes\":[\"FT1\"]");
  verify(service).put(5,new PreferenceService.Input(0,List.of("41"),List.of("FT1"),List.of("OPEN_FIELD_HARVEST")));
 }
 @Test void emptyListsAreAccepted()throws Exception{
  when(service.put(eq(5L),any())).thenReturn(view);assertThat(send(body("0","[]","[]","[]")).getStatus()).isEqualTo(200);
  verify(service).put(5,new PreferenceService.Input(0,List.of(),List.of(),List.of()));
 }
 @Test void dateTimeKeywordOwnerAndMissingFieldsAreRejected()throws Exception{
  for(String extra:List.of("dates\":[\"2026-12-20\"]","startTime\":\"09:00\"","q\":\"사과\"","memberId\":9","registered\":true"))
   rejected(send(BODY.substring(0,BODY.length()-1)+",\""+extra+"}"),400,"INVALID_PREFERENCES",extra);
  for(String field:List.of("expectedVersion","regions","cropCodes","workGroupIds")){
   rejected(send(BODY.replace("\""+field+"\"","\"other\"")),400,"INVALID_PREFERENCES",field);
  }
  verifyNoInteractions(service);
 }
 @Test void wrongTypesAreRejectedBeforeService()throws Exception{
  for(String v:List.of("null","-1","1.5","1.0","\"0\"","true","2147483648","[0]"))rejected(send(body(v,"[]","[]","[]")),400,"INVALID_PREFERENCES",v);
  for(String v:List.of("null","\"41\"","{}","[41]","[null]","[true]","[[\"41\"]]","[{}]")){
   rejected(send(body("0",v,"[]","[]")),400,"INVALID_PREFERENCES","regions "+v);rejected(send(body("0","[]",v,"[]")),400,"INVALID_PREFERENCES","crops "+v);rejected(send(body("0","[]","[]",v)),400,"INVALID_PREFERENCES","groups "+v);
  }
  for(String b:List.of("","null","[]","0","\"x\"","{","{}"))rejected(send(b),400,"INVALID_PREFERENCES","body "+b);
  verifyNoInteractions(service);
 }
 @Test void listSizeLimits()throws Exception{
  when(service.put(eq(5L),any())).thenReturn(view);
  String hundred=Collections.nCopies(100,"\"41\"").toString(),more=Collections.nCopies(101,"\"41\"").toString(),seven=Collections.nCopies(7,"\"OPEN_FIELD_HARVEST\"").toString();
  assertThat(send(body("2147483647",hundred,hundred,"[]")).getStatus()).isEqualTo(200);reset(service);
  rejected(send(body("0",more,"[]","[]")),400,"INVALID_PREFERENCES","regions");rejected(send(body("0","[]",more,"[]")),400,"INVALID_PREFERENCES","crops");rejected(send(body("0","[]","[]",seven)),400,"INVALID_PREFERENCES","groups");verifyNoInteractions(service);
 }
 @Test void nonWorkersAreDeniedWithoutReadingBody()throws Exception{
  Runnable[] sessions={()->SecurityContextHolder.clearContext(),()->login(5,MemberRole.EMPLOYER),()->login(0,MemberRole.WORKER)};
  for(var s:sessions){s.run();rejected(mvc.perform(get(URL)).andReturn().getResponse(),403,"WORKER_ROLE_REQUIRED","get");rejected(send("{}"),403,"WORKER_ROLE_REQUIRED","put");}
  verifyNoInteractions(service);
 }
 @Test void serviceErrorsKeepStatusCodeAndHideDetails()throws Exception{
  for(String code:List.of("PREFERENCES_VERSION_CONFLICT","PREFERENCES_VERSION_EXHAUSTED")){reset(service);when(service.put(anyLong(),any())).thenThrow(new PreferenceException(HttpStatus.CONFLICT,code,"안내"));rejected(send(BODY),409,code,code);}
  reset(service);when(service.put(anyLong(),any())).thenThrow(new org.springframework.dao.DataIntegrityViolationException("SECRET"));var r=send(BODY);rejected(r,409,"PREFERENCES_WRITE_CONFLICT","write");assertThat(r.getContentAsString()).doesNotContain("SECRET");
 }
 @Test void otherMethodsAndMediaTypesAreRejected()throws Exception{
  for(var m:List.of(HttpMethod.POST,HttpMethod.DELETE,HttpMethod.PATCH))assertThat(mvc.perform(request(m,URL).contentType(MediaType.APPLICATION_JSON).content(BODY)).andReturn().getResponse().getStatus()).isEqualTo(405);
  assertThat(mvc.perform(put(URL).contentType(MediaType.TEXT_PLAIN).content(BODY)).andReturn().getResponse().getStatus()).isEqualTo(415);verifyNoInteractions(service);
 }
 // 소스 정적 확인이다.
 @Test void securitySourceLimitsBothMethodsToWorkersAndKeepsCsrf()throws Exception{
  String s=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/com/wonday/farm/auth/SecurityConfig.java"));
  String declaration=s.replaceAll("\\s*\\R\\s*", "");
  for(String m:List.of("GET","PUT"))assertThat(declaration).contains("HttpMethod."+m+", \"/api/me/job-preferences\").hasRole(\"WORKER\")");
  assertThat(s.lines().filter(l->l.contains("ignoringRequestMatchers"))).noneMatch(l->l.contains("job-preferences"));
 }
}
