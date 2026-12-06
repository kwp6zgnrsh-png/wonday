package com.wonday.insurance.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.test.util.ReflectionTestUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationException;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;

class LoginApiTest {
    private final AuthenticationManager manager = mock(AuthenticationManager.class);
    private final SessionAuthenticationStrategy sessions = mock(SessionAuthenticationStrategy.class);
    private final SecurityContextRepository contexts = mock(SecurityContextRepository.class);
    private final LoginApi api = new LoginApi(manager, sessions, contexts);
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final MockHttpServletResponse response = new MockHttpServletResponse();
    private final Logger logger = (Logger) LoggerFactory.getLogger(LoginApi.class);
    private final ListAppender<ILoggingEvent> events = new ListAppender<>();
    @BeforeEach void captureLoginLog() { events.start(); logger.addAppender(events); }
    @AfterEach void clear() {
        logger.detachAppender(events);
        events.stop();
        SecurityContextHolder.clearContext();
    }

    private MemberPrincipal principal() {
        var member = new Member("worker", "hash", "테스트 근로자", MemberRole.WORKER);
        ReflectionTestUtils.setField(member, "id", 7L);
        return new MemberPrincipal(member);
    }
    @Test void authenticatesWithOriginalPasswordAndSavesOnlyAfterSessionStrategy() {
        var principal = principal();
        var authenticated = UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities());
        when(manager.authenticate(any())).thenReturn(authenticated);
        var input = new LoginApi.LoginRequest("  worker  ", " p&w+=한 ");
        assertThat(input.toString()).doesNotContain("worker", "p&w");
        var result = api.login(input, request, response);
        assertThat(result.getStatusCode().value()).isEqualTo(204);
        var credentials = ArgumentCaptor.forClass(Authentication.class);
        var order = inOrder(manager, sessions, contexts);
        order.verify(manager).authenticate(credentials.capture());
        assertThat(credentials.getValue().getName()).isEqualTo("worker");
        assertThat(credentials.getValue().getCredentials()).isEqualTo(" p&w+=한 ");
        order.verify(sessions).onAuthentication(authenticated, request, response);
        order.verify(contexts).saveContext(SecurityContextHolder.getContext(), request, response);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isSameAs(authenticated);
    }
    @Test void rejectsPasswordsBeyond72Utf8BytesBeforeAuthentication() {
        var result = api.login(new LoginApi.LoginRequest("worker", "a".repeat(69) + "한x"), request, response);
        assertThat(result.getStatusCode().value()).isEqualTo(401);
        verifyNoInteractions(manager, sessions, contexts);
    }
    @Test void wrongCredentialsReturn401WithoutCreatingSessionOrSavingAuthentication() {
        when(manager.authenticate(any())).thenThrow(new BadCredentialsException("internal detail"));
        var result = api.login(new LoginApi.LoginRequest("worker", "wrong"), request, response);
        assertThat(result.getStatusCode().value()).isEqualTo(401);
        assertThat(result.getBody()).isNull();
        assertThat(request.getSession(false)).isNull();
        verifyNoInteractions(sessions, contexts);
        assertThat(events.list).isEmpty();
    }
    @Test void accountLookupFailureLogsOnlyDiagnosticTypesAndNeverSavesAuthentication() {
        var cause = new DataAccessResourceFailureException("private account worker-secret password-secret query");
        when(manager.authenticate(any())).thenThrow(new InternalAuthenticationServiceException("private provider detail", cause));
        var result = api.login(new LoginApi.LoginRequest("worker-secret", "password-secret"), request, response);
        assertThat(result.getStatusCode().value()).isEqualTo(401);
        assertThat(result.getBody()).isNull();
        assertThat(request.getSession(false)).isNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verifyNoInteractions(sessions, contexts);
        assertThat(events.list).hasSize(1);
        var event = events.list.getFirst();
        assertThat(event.getLevel()).isEqualTo(Level.ERROR);
        assertThat(event.getFormattedMessage()).contains("LOGIN_AUTHENTICATION_SERVICE_FAILURE",
            "InternalAuthenticationServiceException", "DataAccessResourceFailureException")
            .doesNotContain("worker-secret", "password-secret", "private", "query");
        assertThat(event.getThrowableProxy()).isNull();
    }
    @Test void rejectedSessionCannotPersistAuthentication() {
        var authenticated = UsernamePasswordAuthenticationToken.authenticated("worker", null, java.util.List.of());
        when(manager.authenticate(any())).thenReturn(authenticated);
        doThrow(new SessionAuthenticationException("rejected")).when(sessions).onAuthentication(authenticated, request, response);
        assertThat(api.login(new LoginApi.LoginRequest("worker", "password"), request, response).getStatusCode().value()).isEqualTo(401);
        verifyNoInteractions(contexts);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
