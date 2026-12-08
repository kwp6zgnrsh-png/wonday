package com.wonday.insurance.member;

import com.wonday.insurance.platform.FarmPlatformClient.VerifiedWorker;
import com.wonday.insurance.platform.PlatformLinkService;
import com.wonday.insurance.platform.WorkerIdentity;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
class MemberSignupWriter {
    private final MemberService members;
    private final MemberConsentDraftService drafts;
    private final IdentityCipher cipher;
    private final PlatformLinkService links;
    private final Clock clock;

    @Transactional
    public Member save(MemberAuthApi.SignupRequest request, WorkerIdentity identity, VerifiedWorker worker) {
        Member member = members.register(request.loginId(), request.name(), request.password(), request.nationalityType());
        if (identity != null) member.updateEnrollmentContact(identity.phone(), identity.nationalityType(),
            cipher.encrypt(member.getId(), identity.identityType(), identity.identityNumber()));
        if (request.platformConsentDraft() != null) drafts.save(member.getId(), request.platformConsentDraft());
        if (worker != null) {
            // 회원·식별정보·동의 초안·실제 연결을 같은 트랜잭션으로 저장한다. 연결 실패 시 가입도 롤백한다.
            links.link(member.getId(), worker.workerId(), request.consentVersion(),
                LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS));
        }
        return member;
    }
}
