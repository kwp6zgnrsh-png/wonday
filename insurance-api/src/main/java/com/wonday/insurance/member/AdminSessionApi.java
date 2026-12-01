package com.wonday.insurance.member;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** 기존 관리자 계정의 비밀번호 인증만 수행한다. 계정 생성·권한 승격은 하지 않는다. */
@RestController
@RequestMapping("/api/auth/admin-login")
class AdminSessionApi {
	private final AuthenticationManager authenticationManager;
	private final MemberAccessService access;
	private final CompositeSessionAuthenticationStrategy sessions;
	private final HttpSessionSecurityContextRepository contexts=new HttpSessionSecurityContextRepository();
	AdminSessionApi(AuthenticationManager authenticationManager, MemberAccessService access, CsrfTokenRepository csrf) {
		this.authenticationManager=authenticationManager;this.access=access;
		this.sessions=new CompositeSessionAuthenticationStrategy(List.of(new ChangeSessionIdAuthenticationStrategy(),new CsrfAuthenticationStrategy(csrf)));
	}
	@PostMapping
	ResponseEntity<?> login(@Valid @RequestBody Login body,HttpServletRequest request,HttpServletResponse response) {
		if(request.getQueryString()!=null && !request.getQueryString().isBlank())return invalid();
		if(body.password().getBytes(StandardCharsets.UTF_8).length>72 || body.loginId().codePoints().anyMatch(Character::isISOControl)) return invalid();
		try {
			var authentication=authenticationManager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(body.loginId().trim(),body.password()));
			if(!(authentication.getPrincipal() instanceof MemberPrincipal principal) || principal.role()!=MemberRole.ADMIN) return denied();
			// 인증에 사용한 권한과 현재 DB 권한을 모두 확인한 뒤 세션에 보존한다.
			access.requireAdmin(principal.memberId());
			sessions.onAuthentication(authentication,request,response);
			var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(authentication);
			SecurityContextHolder.setContext(context);contexts.saveContext(context,request,response);
			return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Identity(principal.memberId(),principal.name(),principal.role()));
		} catch(AuthenticationException denied) {return denied();}
		catch(ResponseStatusException denied) {
			if(denied.getStatusCode().value()==401 || denied.getStatusCode().value()==403)return denied();
			throw denied;
		}
	}
	@ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class})
	ResponseEntity<Failure> invalid() {return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(new Failure("INVALID_ADMIN_LOGIN","Invalid administrator sign-in request"));}
	private static ResponseEntity<Failure> denied() {return ResponseEntity.status(HttpStatus.UNAUTHORIZED).cacheControl(CacheControl.noStore()).body(new Failure("ADMIN_LOGIN_FAILED","Administrator credentials could not be verified"));}
	record Login(@NotBlank @Size(max=100) String loginId,@NotBlank @Size(max=72) String password) {
		@Override public String toString(){return "AdminLogin[redacted]";}
	}
	record Identity(long id,String name,MemberRole role) {}
	record Failure(String code,String message) {}
}
