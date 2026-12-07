package com.wonday.farm.banking.accountlink.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.exception.WonbankAccountLinkException;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.member.identity.NationalityType;
import com.wonday.farm.member.identity.testsupport.IdentityTestKeys;
import com.wonday.farm.salary.dto.SalaryAccountRequest;

import jakarta.persistence.LockModeType;

@DisplayName("급여 계좌 연결 준비의 1원 인증 근거와 버전 검증 단위 테스트")
class WonbankAccountLinkPreparationServiceTest extends AccountLinkTestSupport {

	private WonbankAccountLinkPreparationService service() {
		return new WonbankAccountLinkPreparationService(members, memberLinks, accountLinks, requestCrypto, entityManager);
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("인증한 은행·번호·예금주를 대조하고 역할에 맞는 목적과 버전을 고정한다")
	void preparesCurrentProof(MemberRole role) {
		ReflectionTestUtils.setField(member, "role", role.name());
		WonbankAccountLinkPreparation plan = service().prepare(MEMBER, input());
		assertThat(plan.request().scope()).isEqualTo(Purpose.forRole(role));
		assertThat(plan.account().accountNumber()).isEqualTo(NUMBER);
		assertThat(plan.account().accountHolderName()).isEqualTo("인증 회원");
		assertThat(plan.memberVersion()).isEqualTo(3L);
		assertThat(plan.memberLinkVersion()).isEqualTo(4L);
		assertThat(plan.memberLinkId()).isEqualTo(LINK);
		assertThat(plan.wonbankLinkId()).isEqualTo(7L);
		assertThat(plan.accountLinkVersion()).isNull();
		verify(entityManager).refresh(member, LockModeType.PESSIMISTIC_WRITE);
		verify(entityManager).refresh(memberLink, LockModeType.PESSIMISTIC_WRITE);
		verify(proofs).setMaxResults(1);
	}

	@Test
	@DisplayName("기존 동의 설정이 있으면 갱신 후의 버전을 계획에 포함한다")
	void recordsExistingSettingVersion() {
		WonbankAccountLink link = existing(Purpose.SALARY_RECEIVE);
		when(accountLinks.findLockedByMemberIdAndPurpose(MEMBER, Purpose.SALARY_RECEIVE)).thenReturn(Optional.of(link));
		assertThat(service().prepare(MEMBER, input()).accountLinkVersion()).isEqualTo(8L);
		verify(entityManager).refresh(link, LockModeType.PESSIMISTIC_WRITE);
	}

	@Test
	@DisplayName("입력 누락과 음수 버전 및 없는 계좌 참조는 400으로 거절한다")
	void refusesIncompleteInput() {
		assertCode(() -> service().prepare(0L, input()), "INVALID_ACCOUNT_LINK_REQUEST");
		assertCode(() -> service().prepare(MEMBER, null), "INVALID_ACCOUNT_LINK_REQUEST");
		for (SalaryAccountRequest invalid : List.of(
			new SalaryAccountRequest("020", NUMBER, "인증 회원", null, ACCOUNT, GRANT),
			new SalaryAccountRequest("020", NUMBER, "인증 회원", -1L, ACCOUNT, GRANT),
			new SalaryAccountRequest("020", NUMBER, "인증 회원", 3L, null, GRANT),
			new SalaryAccountRequest("020", NUMBER, "인증 회원", 3L, ACCOUNT, null))) {
			assertCode(() -> service().prepare(MEMBER, invalid), "INVALID_ACCOUNT_LINK_REQUEST");
		}
	}

	@Test
	@DisplayName("회원·역할·버전 또는 회원 연결이 바뀌었으면 검증 요청을 만들지 않는다")
	void refusesChangedMemberState() {
		when(members.findByIdForSalaryAccountUpdate(MEMBER)).thenReturn(Optional.empty());
		assertCode(() -> service().prepare(MEMBER, input()), "UNAUTHORIZED");
		when(members.findByIdForSalaryAccountUpdate(MEMBER)).thenReturn(Optional.of(member));
		SalaryAccountRequest original = input();
		doAnswer(invocation -> { ReflectionTestUtils.setField(member, "salaryAccountVersion", 4L); return null; })
			.when(entityManager).refresh(member, LockModeType.PESSIMISTIC_WRITE);
		assertCode(() -> service().prepare(MEMBER, original), "ACCOUNT_LINK_CONFLICT");
		ReflectionTestUtils.setField(member, "role", "ADMIN");
		assertCode(() -> service().prepare(MEMBER, original), "FARM_MEMBER_ROLE_REQUIRED");
	}

	@Test
	@DisplayName("버전 한도와 회원 연결 누락 및 다른 인증 계좌를 거절한다")
	void refusesUnavailableLink() {
		ReflectionTestUtils.setField(member, "salaryAccountVersion", Long.MAX_VALUE);
		assertCode(() -> service().prepare(MEMBER, input()), "ACCOUNT_VERSION_UNAVAILABLE");
		ReflectionTestUtils.setField(member, "salaryAccountVersion", 3L);
		when(memberLinks.findLockedByMemberId(MEMBER)).thenReturn(Optional.empty());
		assertCode(() -> service().prepare(MEMBER, input()), "ACCOUNT_LINK_CONFLICT");
		when(memberLinks.findLockedByMemberId(MEMBER)).thenReturn(Optional.of(memberLink));
		ReflectionTestUtils.setField(memberLink, "verifiedAccountRef", REQUEST);
		assertCode(() -> service().prepare(MEMBER, input()), "ACCOUNT_LINK_CONFLICT");
	}

	@Test
	@DisplayName("성공한 1원 인증의 저장 근거가 없거나 스냅샷이 없으면 재인증을 요구한다")
	void refusesMissingProof() {
		when(proofs.getResultList()).thenReturn(List.of());
		assertCode(() -> service().prepare(MEMBER, input()), "ACCOUNT_LINK_CONFLICT");
		when(proofs.getResultList()).thenReturn(List.<Object[]>of(new Object[] {REQUEST, null}));
		assertCode(() -> service().prepare(MEMBER, input()), "ACCOUNT_LINK_CONFLICT");
	}

	@ParameterizedTest
	@ValueSource(strings = {"bank", "number", "holder"})
	@DisplayName("입력 계좌와 1원 인증 당시 은행·계좌번호·예금주 중 하나가 달라도 거절한다")
	void refusesDifferentAccountProof(String changed) {
		WonbankOneWonStartRequest proof = new WonbankOneWonStartRequest("5", changed.equals("holder") ? "다른 이름" : "인증 회원",
			NationalityType.DOMESTIC, "01012345678", IdentityTestKeys.NUMBER, changed.equals("bank") ? "021" : "020",
			changed.equals("number") ? "1002123456788" : NUMBER);
		String ciphertext = requestCrypto.encrypt(MEMBER, REQUEST, proof);
		when(proofs.getResultList()).thenReturn(List.<Object[]>of(new Object[] {REQUEST, ciphertext}));
		assertCode(() -> service().prepare(MEMBER, input()), "ACCOUNT_LINK_CONFLICT");
	}

	private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, String code) {
		assertThatThrownBy(action).isInstanceOfSatisfying(WonbankAccountLinkException.class,
			error -> assertThat(error.getCode()).isEqualTo(code));
	}
}
