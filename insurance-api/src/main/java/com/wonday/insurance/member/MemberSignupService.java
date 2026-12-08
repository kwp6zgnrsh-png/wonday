package com.wonday.insurance.member;

import com.wonday.insurance.platform.FarmPlatformClient;
import com.wonday.insurance.platform.PlatformLinkService;
import com.wonday.insurance.platform.PlatformVerificationException;
import com.wonday.insurance.platform.WorkerIdentity;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
class MemberSignupService {
    private final MemberConsentDraftService drafts;
    private final FarmPlatformClient farm;
    private final PlatformLinkService links;
    private final MemberSignupWriter writer;

    public Member signup(MemberAuthApi.SignupRequest request) {
        drafts.validate(request.platformConsentDraft(), request.nationalityType());
        WorkerIdentity identity = request.phone() == null && request.identityNumber() == null ? null
            : new WorkerIdentity(request.name(), request.phone(), request.nationalityType(), request.identityNumber());
        FarmPlatformClient.VerifiedWorker worker = null;
        if (Boolean.TRUE.equals(request.platformConsentAccepted())) {
            if (request.platformConsentDraft() == null || identity == null) {
                throw new PlatformVerificationException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Identity and consent are required");
            }
            links.requirePublishedConsentVersion(request.consentVersion());
            // 실제 농업 근로자를 먼저 확인한다. 운영 HTTP 경로에서 DB 쓰기 트랜잭션을 연 채 원격 호출하지 않는다.
            worker = farm.verify(identity);
        }
        try {
            return writer.save(request, identity, worker);
        } catch (DataIntegrityViolationException error) {
            if (error.getCause() instanceof ConstraintViolationException violation
                && violation.getConstraintName() != null && violation.getConstraintName().contains("uq_active_")) {
                throw new PlatformVerificationException(HttpStatus.CONFLICT, "PLATFORM_LINK_CONFLICT", "Farm account is already linked");
            }
            throw error;
        }
    }
}
