package com.wonday.farm.insurance.status;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
@Service
public class InsuranceStatusService {
    private final MemberRepository members;
    private final InsuranceStatusClient client;
    public InsuranceStatusService(MemberRepository members, InsuranceStatusClient client) {
        this.members = members; this.client = client;
    }
    public InsuranceEnrollmentStatus findMine(long memberId) {
        members.findById(memberId).filter(member -> member.memberRole().orElse(null) == MemberRole.WORKER)
            .orElseThrow(() -> new AccessDeniedException("Worker role required"));
        // 회원 조회가 끝난 뒤 원격 호출하며 DB 쓰기 트랜잭션은 열지 않는다.
        return client.find(memberId);
    }
}
