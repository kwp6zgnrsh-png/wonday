package com.wonday.insurance.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import com.wonday.insurance.activity.OperatorFailureWriter;
import com.wonday.insurance.config.SecurityConfig;
import com.wonday.insurance.support.InsuranceAuthClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Real SecurityFilterChain, DaoAuthenticationProvider, BCrypt and session; no DB or Docker. */
@WebMvcTest(controllers = {LoginApi.class, MemberAuthApi.class}, properties = {
    "spring.datasource.url=", "insurance.admin-demo.enabled=false", "insurance.admin-public.enabled=false"})
@Import(SecurityConfig.class)
class JsonLoginSecurityTests {
    static final String PASSWORD = " p&w+=한 ";
    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder encoder;
    @MockitoBean MemberService members;
    @MockitoBean MemberSignupService signup;
    @MockitoBean OperatorFailureWriter operationalLogs;
    @MockitoSpyBean AuthenticationManager authentication;

    @BeforeEach void accounts() {
        when(members.loadUserByUsername(any())).thenThrow(new UsernameNotFoundException("not found"));
        for (String login : java.util.List.of("worker", "admin", "limit")) {
            var member = new Member(login, encoder.encode(login.equals("limit") ? "a".repeat(69) + "한" : PASSWORD),
                "JSON 로그인 검증", login.equals("admin") ? MemberRole.ADMIN : MemberRole.WORKER);
            long id = login.equals("admin") ? 8L : login.equals("limit") ? 9L : 7L;
            ReflectionTestUtils.setField(member, "id", id);
            doReturn(new MemberPrincipal(member)).when(members).loadUserByUsername(login);
            when(members.current(id)).thenReturn(member);
        }
        doThrow(new DataAccessResourceFailureException("synthetic database unavailable"))
            .when(members).loadUserByUsername("lookup-down");
    }

    @Test void jsonLoginRotatesSessionAndCsrfThenLogoutInvalidatesIt() throws Exception {
        var session = new MockHttpSession(); session.setNew(false);
        String oldId = session.getId(), oldToken = csrf(session);
        mvc.perform(authorize(login(" worker ", PASSWORD), session, oldToken))
            .andExpect(status().isNoContent()).andExpect(content().string(""));
        assertThat(session.getId()).isNotEqualTo(oldId);
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.role").value("WORKER")).andExpect(jsonPath("$.id").value(7))
            .andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(authorize(post("/api/auth/logout"), session, oldToken)).andExpect(status().isForbidden());
        mvc.perform(authorize(post("/api/auth/logout"), session, csrf(session))).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
    }

    @Test void existingAdministratorCanLogInWithoutChangingItsRole() throws Exception {
        var session = new MockHttpSession();
        mvc.perform(authorize(login("admin", PASSWORD), session, csrf(session))).andExpect(status().isNoContent());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(8)).andExpect(jsonPath("$.role").value("ADMIN"));
    }

    @Test void csrfIsRequiredEvenForJsonLogin() throws Exception {
        mvc.perform(login("worker", PASSWORD)).andExpect(status().isForbidden());
    }

    @Test void incorrectOrUnknownCredentialsLeaveAnonymousSession() throws Exception {
        for (String login : java.util.List.of("worker", "unknown")) {
            var session = new MockHttpSession();
            mvc.perform(authorize(login(login, "wrong"), session, csrf(session))).andExpect(status().isUnauthorized());
            assertThat(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNull();
            mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        }
    }

    @Test void rejectsQueryAndOldFormButAcceptsJsonWithCharset() throws Exception {
        var session = new MockHttpSession(); String token = csrf(session);
        mvc.perform(authorize(login("worker", PASSWORD).queryParam("loginId", "query-value"), session, token))
            .andExpect(status().isBadRequest());
        mvc.perform(authorize(post("/api/auth/login").contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .content("loginId=worker&password=secret"), session, token)).andExpect(status().isUnsupportedMediaType());
        mvc.perform(authorize(post("/api/auth/login"), session, token)).andExpect(status().isUnsupportedMediaType());
        mvc.perform(authorize(login("worker", PASSWORD).contentType("application/json;charset=UTF-8"), session, token))
            .andExpect(status().isNoContent());
    }

    @Test void malformedOrMissingJsonFieldsNeverAuthenticate() throws Exception {
        for (String body : java.util.List.of("{}", "null", "[]", "{broken", "", "{\"loginId\":\"worker\"}",
                "{\"loginId\":\"worker\",\"password\":\" \"}",
                "{\"loginId\":\"" + "x".repeat(101) + "\",\"password\":\"secret\"}")) {
            var session = new MockHttpSession();
            mvc.perform(authorize(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(body),
                session, csrf(session))).andExpect(status().isBadRequest());
            mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        }
    }

    @Test void numericAndBooleanCredentialsAre400BeforeAuthentication() throws Exception {
        clearInvocations(authentication);
        for (String body : java.util.List.of("{\"loginId\":123,\"password\":\"secret\"}",
                "{\"loginId\":true,\"password\":\"secret\"}",
                "{\"loginId\":\"worker\",\"password\":123}", "{\"loginId\":\"worker\",\"password\":false}")) {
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

    @Test void bcryptLimitCountsUtf8BytesAndPreservesExactPassword() throws Exception {
        var session = new MockHttpSession(); String token = csrf(session), boundary = "a".repeat(69) + "한";
        mvc.perform(authorize(login("limit", boundary + "x"), session, token)).andExpect(status().isUnauthorized());
        mvc.perform(authorize(login("limit", boundary), session, token)).andExpect(status().isNoContent());
    }

    private MockHttpServletRequestBuilder login(String login, String password) {
        return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content(InsuranceAuthClient.jsonCredentials(login, password));
    }
    private MockHttpServletRequestBuilder authorize(MockHttpServletRequestBuilder request, MockHttpSession session, String token) {
        return request.session(session).header("X-CSRF-TOKEN", token).with(r -> {
            r.setRequestedSessionId(session.getId()); r.setRequestedSessionIdValid(true); return r;
        });
    }
    private String csrf(MockHttpSession session) throws Exception {
        return JsonPath.read(mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(), "$.token");
    }
}
