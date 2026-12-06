package com.wonday.farm.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.jayway.jsonpath.JsonPath;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.testsupport.FarmAuthClient;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// 실제 보안 필터 체인·BCrypt·세션을 검증한다. MVC 슬라이스여서 DB/Docker는 필요 없다.
@Tag("integration")
@WebMvcTest(controllers = {LoginApi.class, AuthApi.class})
@Import({SecurityConfig.class, JsonLoginSecurityTests.Accounts.class})
class JsonLoginSecurityTests {
    static final String PASSWORD = " p&w+=한 ";
    @Autowired MockMvc mvc;
    @MockitoSpyBean AuthenticationManager authentication;
    @TestConfiguration(proxyBeanMethods = false)
    static class Accounts {
        @Bean UserDetailsService accounts(PasswordEncoder encoder) {
            String normal = encoder.encode(PASSWORD), limit = encoder.encode("a".repeat(69) + "한");
            return login -> {
                if (login.equals("lookup-down")) throw new DataAccessResourceFailureException("synthetic database unavailable");
                if (!java.util.Set.of("worker", "employer", "limit").contains(login)) throw new UsernameNotFoundException("not found");
                return new FarmPrincipal(7L, login, login.equals("limit") ? limit : normal, "JSON 로그인 검증", login.equals("employer") ? MemberRole.EMPLOYER : MemberRole.WORKER);
            };
        }
    }
    @Test void jsonLoginRotatesSessionAndCsrfThenLogoutInvalidatesIt() throws Exception {
        var session = new MockHttpSession(); session.setNew(false);
        String oldId = session.getId(), oldToken = csrf(session);
        mvc.perform(authorize(login(" worker ", PASSWORD), session, oldToken)).andExpect(status().isNoContent()).andExpect(content().string(""));
        assertThat(session.getId()).isNotEqualTo(oldId);
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("WORKER"))
            .andExpect(jsonPath("$.id").value(7)).andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(authorize(post("/api/auth/logout"), session, oldToken)).andExpect(status().isForbidden());
        mvc.perform(authorize(post("/api/auth/logout"), session, csrf(session))).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
    }
    @Test void employerAlsoKeepsItsExistingRole() throws Exception {
        var session = new MockHttpSession();
        mvc.perform(authorize(login("employer", PASSWORD), session, csrf(session))).andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("EMPLOYER"));
    }
    @Test void csrfIsRequiredEvenForJsonLogin() throws Exception {
        mvc.perform(login("worker", PASSWORD)).andExpect(status().isForbidden());
    }
    @Test void incorrectOrUnknownCredentialsLeaveAnonymousSession() throws Exception {
        for (String user : java.util.List.of("worker", "unknown")) {
            var session = new MockHttpSession();
            mvc.perform(authorize(login(user, "wrong"), session, csrf(session))).andExpect(status().isUnauthorized());
            mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        }
    }
    @Test void rejectsQueryCredentialsAndOldFormButAcceptsJsonWithCharset() throws Exception {
        var session = new MockHttpSession(); String token = csrf(session);
        mvc.perform(authorize(post("/api/auth/login?loginId=worker").contentType(MediaType.APPLICATION_JSON).content(FarmAuthClient.jsonCredentials("worker", PASSWORD)),session,token)).andExpect(status().isBadRequest());
        mvc.perform(authorize(post("/api/auth/login").contentType(MediaType.APPLICATION_FORM_URLENCODED).content(FarmAuthClient.credentials("worker", PASSWORD)),session,token)).andExpect(status().isUnsupportedMediaType());
        mvc.perform(authorize(login("worker", PASSWORD).contentType("application/json;charset=UTF-8"),session,token)).andExpect(status().isNoContent());
    }
    @Test void malformedOrMissingJsonFieldsNeverAuthenticate() throws Exception {
        for (String body : java.util.List.of("{}", "null", "[]", "{broken", "", "{\"loginId\":\"worker\"}", "{\"loginId\":\"worker\",\"password\":\" \"}")) {
            var session = new MockHttpSession();
            mvc.perform(authorize(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body),session,csrf(session))).andExpect(status().isBadRequest());
            mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        }
    }
    @Test void numericAndBooleanCredentialsAre400BeforeAuthentication() throws Exception {
        clearInvocations(authentication);
        for (String body : java.util.List.of(
                "{\"loginId\":123,\"password\":\"secret\"}",
                "{\"loginId\":true,\"password\":\"secret\"}",
                "{\"loginId\":\"worker\",\"password\":123}",
                "{\"loginId\":\"worker\",\"password\":false}")) {
            var session = new MockHttpSession();
            mvc.perform(authorize(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body),
                session, csrf(session))).andExpect(status().isBadRequest());
            assertThat(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNull();
            mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        }
        verify(authentication, never()).authenticate(any());
    }
    @Test void accountLookupFailureKeepsAnonymousSessionWithoutRotation() throws Exception {
        var session = new MockHttpSession(); session.setNew(false);
        String oldId = session.getId(), token = csrf(session);
        mvc.perform(authorize(login("lookup-down", PASSWORD), session, token)).andExpect(status().isUnauthorized());
        assertThat(session.getId()).isEqualTo(oldId);
        assertThat(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNull();
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
    }
    @Test void bcryptLimitStillCountsUtf8BytesAndPreservesExactPassword() throws Exception {
        var session = new MockHttpSession(); String token = csrf(session), boundary = "a".repeat(69) + "한";
        mvc.perform(authorize(login("limit", boundary + "x"),session,token)).andExpect(status().isUnauthorized());
        mvc.perform(authorize(login("limit", boundary),session,token)).andExpect(status().isNoContent());
    }
    private MockHttpServletRequestBuilder login(String user, String password) {
        return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(FarmAuthClient.jsonCredentials(user,password));
    }
    private MockHttpServletRequestBuilder authorize(MockHttpServletRequestBuilder request, MockHttpSession session, String token) {
        return request.session(session).header("X-CSRF-TOKEN",token).with(r -> { r.setRequestedSessionId(session.getId());r.setRequestedSessionIdValid(true);return r; });
    }
    private String csrf(MockHttpSession session) throws Exception {
        return JsonPath.read(mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(),"$.token");
    }
}
