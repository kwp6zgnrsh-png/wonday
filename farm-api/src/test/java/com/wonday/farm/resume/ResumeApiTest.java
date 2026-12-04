package com.wonday.farm.resume;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.member.MemberRole;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.List;
class ResumeApiTest {
 final ResumeService service=mock(ResumeService.class);
 final FarmPrincipal member=mock(FarmPrincipal.class);
 final org.springframework.test.web.servlet.MockMvc mvc=MockMvcBuilders.standaloneSetup(new ResumeApi(service)).setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
 @BeforeEach void setup(){when(member.memberId()).thenReturn(7L);when(member.role()).thenReturn(MemberRole.WORKER);SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(member,null,List.of()));when(service.get(7)).thenReturn(new ResumeService.View(false,"","",null,0,null));}
 @AfterEach void clear(){SecurityContextHolder.clearContext();}
 @Test void ownReadIsNotCached()throws Exception{var r=mvc.perform(get("/api/me/resume")).andReturn().getResponse();assertThat(r.getStatus()).isEqualTo(200);assertThat(r.getHeader("Cache-Control")).contains("no-store");verify(service).get(7);}
 @Test void putUsesSessionOwnerNotBodyOwner()throws Exception{when(service.put(eq(7L),any())).thenReturn(new ResumeService.View(true,"","",null,1,java.time.OffsetDateTime.parse("2026-12-03T00:00:00Z")));var r=mvc.perform(put("/api/me/resume").contentType("application/json").content("{\"expectedVersion\":0,\"summary\":\"\",\"experience\":\"\",\"vehicleOwnership\":null}")).andReturn().getResponse();assertThat(r.getStatus()).isEqualTo(200);verify(service).put(eq(7L),any());}
 @Test void employerCannotReadWorkerResume()throws Exception{when(member.role()).thenReturn(MemberRole.EMPLOYER);assertThat(mvc.perform(get("/api/me/resume")).andReturn().getResponse().getStatus()).isEqualTo(403);verifyNoInteractions(service);}
 @Test void malformedBodyIs400()throws Exception{var r=mvc.perform(put("/api/me/resume").contentType("application/json").content("{")).andReturn().getResponse();assertThat(r.getStatus()).isEqualTo(400);verifyNoInteractions(service);}
 // 단위 검증 보완(검증자 작성, 2026-12-03). 위 검사와 기대값은 바꾸지 않았다.
 static final String BODY="{\"expectedVersion\":0,\"summary\":\"a\",\"experience\":\"b\",\"vehicleOwnership\":\"OWNED\"}";
 org.springframework.mock.web.MockHttpServletResponse send(String body)throws Exception{return mvc.perform(put("/api/me/resume").contentType("application/json").content(body)).andReturn().getResponse();}
 void noStore(org.springframework.mock.web.MockHttpServletResponse r){assertThat(r.getHeader("Cache-Control")).contains("no-store");}
 @Test void bodyMemberIdIsIgnoredAndFieldsAreExact()throws Exception{when(service.put(eq(7L),any())).thenReturn(new ResumeService.View(true,"a","b","OWNED",1,java.time.OffsetDateTime.parse("2026-12-03T00:00:00Z")));var r=send(BODY.replace("{\"e","{\"memberId\":8,\"id\":8,\"e"));assertThat(r.getStatus()).isEqualTo(200);noStore(r);verify(service).put(7L,new ResumeService.Input(0,"a","b","OWNED"));verifyNoMoreInteractions(service);assertThat(r.getContentAsString()).contains("\"registered\":true","\"version\":1","2026-12-03T00:00:00Z").doesNotContain("memberId");}
 @Test void unregisteredReadShape()throws Exception{assertThat(mvc.perform(get("/api/me/resume")).andReturn().getResponse().getContentAsString()).contains("\"registered\":false","\"summary\":\"\"","\"vehicleOwnership\":null","\"version\":0","\"updatedAt\":null");}
 @Test void missingOrInvalidPrincipalAndEmployerAreForbidden()throws Exception{when(member.role()).thenReturn(MemberRole.EMPLOYER);var a=send(BODY);assertThat(a.getStatus()).isEqualTo(403);noStore(a);assertThat(a.getContentAsString()).contains("WORKER_ROLE_REQUIRED");when(member.role()).thenReturn(MemberRole.WORKER);when(member.memberId()).thenReturn(0L);assertThat(send(BODY).getStatus()).isEqualTo(403);SecurityContextHolder.clearContext();assertThat(mvc.perform(get("/api/me/resume")).andReturn().getResponse().getStatus()).isEqualTo(403);verifyNoInteractions(service);}
 @Test void serviceErrorsKeepStatusCodeAndNoStore()throws Exception{for(var c:new Object[][]{{409,"RESUME_VERSION_CONFLICT"},{409,"RESUME_VERSION_EXHAUSTED"},{400,"INVALID_RESUME"},{403,"WORKER_ROLE_REQUIRED"}}){doThrow(new ResumeException(org.springframework.http.HttpStatus.valueOf((int)c[0]),(String)c[1],"m")).when(service).put(eq(7L),any());var r=send(BODY);assertThat(r.getStatus()).isEqualTo(c[0]);assertThat(r.getContentAsString()).contains((String)c[1]);noStore(r);}
  doThrow(new org.springframework.dao.DataIntegrityViolationException("secret-sql")).when(service).put(eq(7L),any());var r=send(BODY);assertThat(r.getStatus()).isEqualTo(409);noStore(r);assertThat(r.getContentAsString()).contains("RESUME_WRITE_CONFLICT").doesNotContain("secret-sql");}
 @Test void emptyArrayAndNonJsonBodiesNeverReachService()throws Exception{for(var b:new String[]{"","[]","\"x\"","{\"expectedVersion\":\"x\"}","{\"expectedVersion\":99999999999}","{\"summary\":{}}"})assertThat(send(b).getStatus()).as(b).isEqualTo(400);assertThat(mvc.perform(put("/api/me/resume").contentType("text/plain").content(BODY)).andReturn().getResponse().getStatus()).isEqualTo(415);verifyNoInteractions(service);}
 // [회귀 R-2] 다른 쓰기 API처럼 JSON 자료형이 다르면 자동 변환하지 않고 400이어야 한다.
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"0.9","\"0\"","1.0"}) void nonIntegerVersionIsRejected(String version)throws Exception{var r=send(BODY.replace("\"expectedVersion\":0","\"expectedVersion\":"+version));verify(service,never()).put(anyLong(),any());assertThat(r.getStatus()).isEqualTo(400);}
 @org.junit.jupiter.params.ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"123","true","[]","{}"}) void nonStringSummaryIsRejected(String summary)throws Exception{var r=send(BODY.replace("\"summary\":\"a\"","\"summary\":"+summary));verify(service,never()).put(anyLong(),any());assertThat(r.getStatus()).isEqualTo(400);}

 @org.junit.jupiter.params.ParameterizedTest
 @org.junit.jupiter.params.provider.ValueSource(strings={"123","true","[]","{}"})
 void nonStringExperienceIsRejected(String value)throws Exception{
  var r=send(BODY.replace("\"experience\":\"b\"","\"experience\":"+value));
  assertThat(r.getStatus()).isEqualTo(400);noStore(r);assertThat(r.getContentAsString()).contains("INVALID_RESUME");verifyNoInteractions(service);
 }
 @org.junit.jupiter.params.ParameterizedTest
 @org.junit.jupiter.params.provider.ValueSource(strings={"123","true","[]","{}"})
 void nonStringVehicleOwnershipIsRejected(String value)throws Exception{
  var r=send(BODY.replace("\"vehicleOwnership\":\"OWNED\"","\"vehicleOwnership\":"+value));
  assertThat(r.getStatus()).isEqualTo(400);noStore(r);assertThat(r.getContentAsString()).contains("INVALID_RESUME");verifyNoInteractions(service);
 }
 @Test void blankContentAndNullVehicleAreAcceptedWithoutChangingWhitespace()throws Exception{
  when(service.put(eq(7L),any())).thenReturn(new ResumeService.View(true," ","",null,1,java.time.OffsetDateTime.parse("2026-12-03T00:00:00Z")));
  var r=send("{\"expectedVersion\":0,\"summary\":\" \",\"experience\":\"\",\"vehicleOwnership\":null}");
  assertThat(r.getStatus()).isEqualTo(200);noStore(r);verify(service).put(7L,new ResumeService.Input(0," ","",null));
 }
}
