package com.wonday.farm.work.api;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import com.wonday.farm.auth.FarmPrincipal;
import com.wonday.farm.work.exception.*;
import com.wonday.farm.work.service.PostingApplicantGroupService;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
// 검증자 작성(2026-12-04). standalone MVC라 실제 Security 필터는 실행하지 않는다.
class PostingApplicantGroupApiTest{
 static final String URL="/api/job-postings/1/applicant-groups";
 final PostingApplicantGroupService service=mock(PostingApplicantGroupService.class);
 final MockMvc mvc=MockMvcBuilders.standaloneSetup(new PostingApplicantGroupApi(service)).setControllerAdvice(new WorkApplicantErrorHandler()).setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
 @BeforeEach void login(){var p=mock(FarmPrincipal.class);when(p.memberId()).thenReturn(2002L);SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(p,null,List.of()));}
 @AfterEach void clear(){SecurityContextHolder.clearContext();}
 MockHttpServletResponse call(String url)throws Exception{return mvc.perform(get(url)).andReturn().getResponse();}
 void rejected(MockHttpServletResponse r,int status,String code)throws Exception{assertThat(r.getStatus()).isEqualTo(status);assertThat(r.getContentAsString()).contains("\"code\":\""+code+"\"").doesNotContain("SECRET");assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");}
 @Test void usesSessionEmployerAndReturnsNoStoreJson()throws Exception{
  when(service.list(2002,1,"WITHDRAWN","50","abc")).thenReturn(new PostingApplicantGroupService.Page(1,List.of(new PostingApplicantGroupService.Person(5,"가상",null,"NOT_REGISTERED",List.of(new PostingApplicantGroupService.DateItem(9,11,LocalDate.of(2026,12,20),2,"NOT_SELECTED","WITHDRAWN","WORKER_WITHDRAWN")))),null,false));
  var r=call(URL+"?status=WITHDRAWN&limit=50&cursor=abc");assertThat(r.getStatus()).isEqualTo(200);assertThat(r.getHeader("Cache-Control")).isEqualTo("no-store");
  assertThat(r.getContentAsString()).contains("\"workDate\":\"2026-12-20\"").contains("\"maskedPhone\":null").contains("\"nextCursor\":null").contains("\"hasMore\":false").doesNotContain("\"phone\":").doesNotContain("total");
 }
 @Test void missingQueryPassesNulls()throws Exception{call(URL);verify(service).list(2002,1,null,null,null);}
 @Test void noSessionIsForbiddenBeforeService()throws Exception{SecurityContextHolder.clearContext();rejected(call(URL),403,"EMPLOYER_ROLE_REQUIRED");rejected(call("/api/job-postings/abc/applicant-groups"),403,"EMPLOYER_ROLE_REQUIRED");verifyNoInteractions(service);}
 @Test void badPathAndParametersAreRejected()throws Exception{
  for(String p:List.of("0","-1","01","abc","1.5","9223372036854775808","99999999999999999999"))rejected(call("/api/job-postings/"+p+"/applicant-groups"),400,"INVALID_REQUEST");
  for(String q:List.of("employerId=1","page=1","status=ALL&status=ALL","limit=20&limit=50","cursor=a&cursor=b"))rejected(call(URL+"?"+q),400,"INVALID_REQUEST");verifyNoInteractions(service);
 }
 @Test void errorsAreMappedWithoutDetails()throws Exception{
  var cases=new LinkedHashMap<RuntimeException,String>();cases.put(WorkApplicantException.posting(),"404 JOB_POSTING_NOT_FOUND");cases.put(WorkApplicantException.cursor(),"400 INVALID_CURSOR");cases.put(new AccessDeniedException("SECRET"),"403 EMPLOYER_ROLE_REQUIRED");cases.put(new org.springframework.dao.QueryTimeoutException("SECRET"),"503 SERVICE_UNAVAILABLE");cases.put(new IllegalStateException("SECRET"),"500 INTERNAL_SERVER_ERROR");
  for(var c:cases.entrySet()){reset(service);when(service.list(anyLong(),anyLong(),any(),any(),any())).thenThrow(c.getKey());rejected(call(URL),Integer.parseInt(c.getValue().substring(0,3)),c.getValue().substring(4));}
 }
 @Test void writesAreNotAccepted()throws Exception{for(var m:List.of(HttpMethod.POST,HttpMethod.PUT,HttpMethod.PATCH,HttpMethod.DELETE))mvc.perform(request(m,URL).contentType(MediaType.APPLICATION_JSON).content("{}"));verifyNoInteractions(service);
  assertThat(Arrays.stream(PostingApplicantGroupApi.class.getDeclaredMethods()).flatMap(m->Arrays.stream(m.getAnnotations())).map(a->a.annotationType().getSimpleName()).filter(n->n.endsWith("Mapping"))).containsExactly("GetMapping");}
 // 소스 정적 확인이다.
 @Test void securitySourceRequiresEmployerBeforeTheFallbackAndReturnsJson403()throws Exception{
  String s=java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/com/wonday/farm/auth/SecurityConfig.java"));
  String declaration=s.replaceAll("\\s*\\R\\s*", "");String rule="HttpMethod.GET, \"/api/job-postings/*/applicant-groups\").hasRole(\"EMPLOYER\")";
  assertThat(declaration).contains(rule).contains("getServletPath().matches(\"/api/job-postings/[^/]+/applicant-groups\")");assertThat(declaration.indexOf(rule)).isLessThan(declaration.indexOf("anyRequest().denyAll()"));
  assertThat(s.lines().filter(l->l.contains("ignoringRequestMatchers"))).noneMatch(l->l.contains("applicant-groups"));
 }
}
