package com.wonday.farm.auth;

import com.wonday.farm.member.signup.serialization.SignupStringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.annotation.JsonDeserialize;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LoginApi {
    private static final Logger log = LoggerFactory.getLogger(LoginApi.class);
    private final AuthenticationManager authentication;
    private final SessionAuthenticationStrategy sessions;
    private final SecurityContextRepository contexts;

    LoginApi(AuthenticationManager authentication, SessionAuthenticationStrategy sessions, SecurityContextRepository contexts) {
        this.authentication = authentication;
        this.sessions = sessions;
        this.contexts = contexts;
    }

    @PostMapping(value = "/api/auth/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> login(@Valid @RequestBody LoginRequest credentials,
            HttpServletRequest request, HttpServletResponse response) {
        // BCrypt는 UTF-8 바이트 길이로 검사하고, 비밀번호의 공백을 변경하지 않는다.
        if (PasswordPolicy.exceedsBcryptLimit(credentials.password())) return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        try {
            var result = authentication.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                credentials.loginId().trim(), credentials.password()));
            // 폼 로그인과 동일하게 세션 ID와 CSRF를 교체한 뒤 서버 세션에 인증을 저장한다.
            sessions.onAuthentication(result, request, response);
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(result);
            SecurityContextHolder.setContext(context);
            contexts.saveContext(context, request, response);
            return ResponseEntity.noContent().build();
        } catch (AuthenticationServiceException unavailable) {
            // 원시 예외 메시지·스택에는 쿼리나 식별정보가 포함될 수 있어 타입만 남긴다.
            log.error("LOGIN_AUTHENTICATION_SERVICE_FAILURE type={} causeType={}",
                unavailable.getClass().getSimpleName(), unavailable.getCause() == null
                    ? "none" : unavailable.getCause().getClass().getSimpleName());
            SecurityContextHolder.clearContext();
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        } catch (AuthenticationException rejected) {
            SecurityContextHolder.clearContext();
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
    }

    record LoginRequest(
            @NotBlank @Size(max = 100) @JsonDeserialize(using = SignupStringDeserializer.class) String loginId,
            @NotBlank @JsonDeserialize(using = SignupStringDeserializer.class) String password) {
        @Override public String toString() { return "LoginRequest[redacted]"; }
    }
}
