package com.wonday.insurance.member;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service @RequiredArgsConstructor
class MemberSignupService {
 private final MemberService members;
 private final MemberConsentDraftService drafts;
 @Transactional public Member signup(MemberAuthApi.SignupRequest request) {
  drafts.validate(request.platformConsentDraft(),request.nationalityType());
  Member member=members.register(request.loginId(),request.name(),request.password(),request.nationalityType());
  if(request.platformConsentDraft()!=null)drafts.save(member.getId(),request.platformConsentDraft());
  return member;
 }
}
