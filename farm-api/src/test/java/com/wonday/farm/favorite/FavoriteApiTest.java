package com.wonday.farm.favorite;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import java.time.Instant;
import java.util.List;
import com.wonday.farm.auth.FarmPrincipal;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
// Standalone MVC does not run the actual CSRF/session filter chain.
class FavoriteApiTest{
 final FavoriteService service=mock(FavoriteService.class);
 final MockMvc mvc=MockMvcBuilders.standaloneSetup(new FavoriteApi(service)).setControllerAdvice(new FavoriteErrorHandler())
  .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
 final String key="12345678-1234-4123-8123-123456789abc";
 @BeforeEach void login(){
  var worker=mock(FarmPrincipal.class);when(worker.memberId()).thenReturn(5L);
  SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(worker,null,List.of()));
 }
 @AfterEach void clear(){SecurityContextHolder.clearContext();}
 @Test void putAndDeleteUseSessionOwnerAndRequestKey()throws Exception{
  when(service.change(5,101,true,0,key)).thenReturn(new FavoriteResponses.State(101,true,true,1,Instant.parse("2026-12-03T00:00:00Z"),Instant.parse("2026-12-03T00:00:00Z")));
  var result=mvc.perform(put("/api/me/favorites/101").contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key",key).content("{\"expectedVersion\":0}")).andReturn().getResponse();
  assertThat(result.getStatus()).isEqualTo(200);assertThat(result.getHeader("Cache-Control")).isEqualTo("no-store");
  mvc.perform(delete("/api/me/favorites/101").contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key",key).content("{\"expectedVersion\":1}"));
  verify(service).change(5,101,true,0,key);verify(service).change(5,101,false,1,key);
 }
 @Test void malformedVersionAndExtraIdentityAreRejectedBeforeService()throws Exception{
  for(String body:List.of("{}","null","{\"expectedVersion\":-1}","{\"expectedVersion\":1.5}","{\"expectedVersion\":\"0\"}","{\"expectedVersion\":0,\"workerId\":9}")){
   var result=mvc.perform(put("/api/me/favorites/101").contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key",key).content(body)).andReturn().getResponse();
   assertThat(result.getStatus()).as(body).isEqualTo(400);
  }
  verifyNoInteractions(service);
 }
 @Test void summaryAndStatusAreScopedToPrincipal()throws Exception{
  when(service.count(5)).thenReturn(new FavoriteResponses.Count(0));
  var result=mvc.perform(get("/api/me/favorites/summary")).andReturn().getResponse();
  assertThat(result.getStatus()).isEqualTo(200);assertThat(result.getContentAsString()).contains("\"totalCount\":0");
  mvc.perform(get("/api/me/favorites/status").param("postingIds","101,102"));
  verify(service).states(5,List.of(101L,102L));
 }

 // ── 2026-12-03 단위 검증 보완(검증자) ──
 org.springframework.mock.web.MockHttpServletResponse write(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder r,String body)throws Exception{
  return mvc.perform(r.contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse();
 }
 @Test void missingOrRepeatedKeyIsRejectedBeforeService()throws Exception{
  for(var method:List.of("PUT","DELETE")){
   var m=org.springframework.http.HttpMethod.valueOf(method);
   assertThat(write(request(m,"/api/me/favorites/101"),"{\"expectedVersion\":0}").getStatus()).isEqualTo(400);
   assertThat(write(request(m,"/api/me/favorites/101").header("Idempotency-Key",key,"22345678-1234-4123-8123-123456789abc"),"{\"expectedVersion\":0}").getStatus()).isEqualTo(400);
  }
  verifyNoInteractions(service);
 }
 @Test void moreMalformedBodiesAndPathsAreRejectedBeforeService()throws Exception{
  for(String body:List.of("","[]","{","0","{\"expectedVersion\":null}","{\"expectedVersion\":true}","{\"expectedVersion\":9223372036854775808}","{\"expectedVersion\":0,\"favoritedAt\":\"2026-12-03T00:00:00Z\"}"))
   for(var m:List.of(org.springframework.http.HttpMethod.PUT,org.springframework.http.HttpMethod.DELETE))
    assertThat(write(request(m,"/api/me/favorites/101").header("Idempotency-Key",key),body).getStatus()).as(m+body).isEqualTo(400);
  assertThat(write(put("/api/me/favorites/abc").header("Idempotency-Key",key),"{\"expectedVersion\":0}").getStatus()).isEqualTo(400);
  verifyNoInteractions(service);
 }
 @Test void errorsKeepCodeStatusAndNoStoreWithoutInternalDetail()throws Exception{
  var cases=new java.util.LinkedHashMap<RuntimeException,String>();
  cases.put(FavoriteException.invalid(),"400 INVALID_REQUEST");
  cases.put(FavoriteException.conflict("IDEMPOTENCY_KEY_CONFLICT"),"409 IDEMPOTENCY_KEY_CONFLICT");
  cases.put(FavoriteException.conflict("FAVORITE_VERSION_CONFLICT"),"409 FAVORITE_VERSION_CONFLICT");
  cases.put(new FavoriteException(org.springframework.http.HttpStatus.NOT_FOUND,"JOB_POSTING_NOT_FOUND"),"404 JOB_POSTING_NOT_FOUND");
  cases.put(new org.springframework.security.access.AccessDeniedException("SECRET"),"403 WORKER_ROLE_REQUIRED");
  cases.put(new org.springframework.dao.DataIntegrityViolationException("SECRET"),"503 FAVORITE_RESULT_UNAVAILABLE");
  cases.put(new org.springframework.dao.CannotAcquireLockException("SECRET"),"503 FAVORITE_RESULT_UNAVAILABLE");
  cases.put(new IllegalStateException("SECRET"),"500 INTERNAL_SERVER_ERROR");
  for(var c:cases.entrySet()){
   reset(service);when(service.change(5,101,true,0,key)).thenThrow(c.getKey());
   var r=write(put("/api/me/favorites/101").header("Idempotency-Key",key),"{\"expectedVersion\":0}");
   assertThat(r.getStatus()+" "+r.getContentAsString()).startsWith(c.getValue().substring(0,3)).contains("\"code\":\""+c.getValue().substring(4)+"\"").doesNotContain("SECRET");
   assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
  }
 }
 @Test void noPrincipalIsRejectedForEveryRoute()throws Exception{
  SecurityContextHolder.clearContext();
  for(String path:List.of("/api/me/favorites","/api/me/favorites/summary","/api/me/favorites/status?postingIds=1"))
   assertThat(mvc.perform(get(path)).andReturn().getResponse().getStatus()).as(path).isEqualTo(403);
  assertThat(write(put("/api/me/favorites/101").header("Idempotency-Key",key),"{\"expectedVersion\":0}").getStatus()).isEqualTo(403);
  assertThat(write(delete("/api/me/favorites/101").header("Idempotency-Key",key),"{\"expectedVersion\":0}").getStatus()).isEqualTo(403);
  verifyNoInteractions(service);
 }
 @Test void listUsesDefaultsSessionOwnerAndIgnoresClientWorkerId()throws Exception{
  when(service.page(5,20,null)).thenReturn(new FavoriteResponses.Page(List.of(),null,false));
  var r=mvc.perform(get("/api/me/favorites").param("workerId","9")).andReturn().getResponse();
  assertThat(r.getStatus()).isEqualTo(200);assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");assertThat(r.getContentAsString()).contains("\"items\":[]").contains("\"hasMore\":false");
  mvc.perform(get("/api/me/favorites").param("limit","50").param("cursor","abc"));
  verify(service).page(5,20,null);verify(service).page(5,50,"abc");verifyNoMoreInteractions(service);
  assertThat(mvc.perform(get("/api/me/favorites").param("limit","x")).andReturn().getResponse().getStatus()).isEqualTo(400);
 }
 @Test void statusIdListIsStrictlyValidated()throws Exception{
  for(String ids:List.of("","0","01","-1","1,","1,,2"," 1","1 ,2","a","9223372036854775808",String.join(",",java.util.Collections.nCopies(101,"1"))))
   assertThat(mvc.perform(get("/api/me/favorites/status").param("postingIds",ids)).andReturn().getResponse().getStatus()).as(ids).isEqualTo(400);
  assertThat(mvc.perform(get("/api/me/favorites/status")).andReturn().getResponse().getStatus()).isEqualTo(400);
  verifyNoInteractions(service);
 }
 @Test void otherMethodsAndMediaTypesAreNotAccepted()throws Exception{
  assertThat(mvc.perform(post("/api/me/favorites/101").contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key",key).content("{\"expectedVersion\":0}")).andReturn().getResponse().getStatus()).isEqualTo(405);
  assertThat(mvc.perform(put("/api/me/favorites/101").contentType(MediaType.TEXT_PLAIN).header("Idempotency-Key",key).content("{\"expectedVersion\":0}")).andReturn().getResponse().getStatus()).isEqualTo(415);
  verifyNoInteractions(service);
 }
 // 소스 정적 확인이다. 실제 Security 필터·CSRF 체인을 실행하지 않는다.
 @Test void securitySourceDeclaresWorkerRoleForEachMethodAndDoesNotIgnoreCsrf()throws Exception{
  String source=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/com/wonday/farm/auth/SecurityConfig.java"));
  String declaration=source.replaceAll("\\s*\\R\\s*", "");
  assertThat(declaration).contains("HttpMethod.GET, \"/api/me/favorites\", \"/api/me/favorites/*\").hasRole(\"WORKER\")")
   .contains("HttpMethod.PUT, \"/api/me/favorites/*\").hasRole(\"WORKER\")").contains("HttpMethod.DELETE, \"/api/me/favorites/*\").hasRole(\"WORKER\")");
  assertThat(source.lines().filter(l->l.contains("ignoringRequestMatchers"))).noneMatch(l->l.contains("favorites"));
 }
}
