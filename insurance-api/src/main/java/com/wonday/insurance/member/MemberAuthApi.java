package com.wonday.insurance.member;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
class MemberAuthApi {

	private final MemberService members;
    private final MemberSignupService signupService;

	@PostMapping("/signup")
	@ResponseStatus(HttpStatus.CREATED)
	MemberResponse signup(@Valid @RequestBody SignupRequest request) {
		Member member = signupService.signup(request);
		return response(member);
	}

	@GetMapping("/csrf")
	CsrfResponse csrf(CsrfToken csrfToken) {
		return new CsrfResponse(csrfToken.getHeaderName(), csrfToken.getToken());
	}

	@GetMapping("/me")
	MemberResponse me(@AuthenticationPrincipal MemberPrincipal principal) {
		// 세션에는 인증·회원 ID를 유지하고, 새 회원 속성은 DB에서 읽어 기존 로그인 세션도 사용할 수 있게 한다.
		return response(members.current(principal.memberId()));
	}

	private static MemberResponse response(Member member) {
		return new MemberResponse(member.getId(), member.getName(), member.getRole(), member.getNationalityType());
	}

    @org.springframework.web.bind.annotation.ExceptionHandler(com.wonday.insurance.platform.PlatformVerificationException.class)
    org.springframework.http.ResponseEntity<SignupError> linkingFailed(com.wonday.insurance.platform.PlatformVerificationException error) {
        String message = "WORKER_IDENTITY_NOT_MATCHED".equals(error.getCode())
            ? "인증정보가 다릅니다. 도농인력중개플랫폼에 등록된 본인정보를 확인해 주세요."
            : "도농인력중개플랫폼 연동을 완료하지 못했습니다. 입력 정보와 연결 상태를 확인해 주세요.";
        return org.springframework.http.ResponseEntity.status(error.getStatus())
            .cacheControl(org.springframework.http.CacheControl.noStore()).body(new SignupError(error.getCode(), message));
    }
    record SignupError(String code, String message) {}

	record SignupRequest(
		@NotBlank @Size(max = 100) String loginId,
		@NotBlank @Size(max = 100) String name,
		@NotBlank @Size(min = 8, max = 72) String password,
		NationalityType nationalityType,
        MemberConsentDraftService.Draft platformConsentDraft,
        @Pattern(regexp = "[0-9]{10,11}") String phone,
        @Pattern(regexp = "[0-9]{13}") String identityNumber,
        Boolean platformConsentAccepted,
        @Size(max = 64) String consentVersion
	) {
		SignupRequest {
			// 기존 3개 필드 요청은 내국인 가입으로 유지한다. 잘못된 enum 값은 역직렬화 단계에서 거부된다.
			nationalityType = nationalityType == null ? NationalityType.DOMESTIC : nationalityType;
		}
        @Override
        public String toString() { return "SignupRequest[REDACTED]"; }
	}

	record CsrfResponse(String headerName, String token) {}

	record MemberResponse(long id, String name, MemberRole role, NationalityType nationalityType) {}
}
