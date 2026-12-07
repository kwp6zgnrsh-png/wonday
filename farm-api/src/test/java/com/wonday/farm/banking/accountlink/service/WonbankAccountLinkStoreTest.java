package com.wonday.farm.banking.accountlink.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.farm.banking.accountlink.dto.WonbankAccountGrantVerificationResponse;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.banking.accountlink.exception.WonbankAccountLinkException;
import com.wonday.farm.member.MemberRole;
import com.wonday.farm.salary.dto.SalaryAccountResponse;
import com.wonday.farm.salary.entity.MemberSalaryAccount;

import jakarta.persistence.LockModeType;

@DisplayName("급여 계좌 저장의 검증 후 재확인과 설정 교체 단위 테스트")
class WonbankAccountLinkStoreTest extends AccountLinkTestSupport {

	private WonbankAccountLinkStore store() {
		return new WonbankAccountLinkStore(members, accounts, memberLinks, accountLinks, accountCrypto, entityManager, CLOCK);
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("신규 연결은 동의·암호화 계좌와 증가한 회원 버전을 저장하고 원문 번호를 응답하지 않는다")
	void savesNewConnection(MemberRole role) {
		ReflectionTestUtils.setField(member, "role", role.name());
		SalaryAccountResponse result = store().save(plan(null), verified(null));
		assertThat(result.registered()).isTrue();
		assertThat(result.version()).isEqualTo(4L);
		assertThat(result.accountHolderName()).isEqualTo("인증 회원");
		assertThat(result.maskedAccountNumber()).doesNotContain(NUMBER).endsWith("6789");
		ArgumentCaptor<WonbankAccountLink> links = ArgumentCaptor.forClass(WonbankAccountLink.class);
		verify(accountLinks).save(links.capture());
		assertThat(links.getValue().getPurpose()).isEqualTo(Purpose.forRole(role));
		assertThat(links.getValue().getGrantRef()).isEqualTo(GRANT);
		assertThat(links.getValue().getVerifiedAt()).isEqualTo(NOW.minusSeconds(1));
		ArgumentCaptor<MemberSalaryAccount> saved = ArgumentCaptor.forClass(MemberSalaryAccount.class);
		verify(accounts).saveAndFlush(saved.capture());
		assertThat(saved.getValue().ciphertextForDecryption()).doesNotContain(NUMBER);
		assertThat(accountCrypto.maskedAccountNumber(MEMBER, "020", saved.getValue().ciphertextForDecryption()))
			.isEqualTo(result.maskedAccountNumber());
		verify(accountLinks).flush();
		verify(members).flush();
	}

	@Test
	@DisplayName("기존 동의와 급여 계좌는 교체하고 이전 역할의 연결은 해제한다")
	void replacesSettingAndUnlinksPreviousPurpose() {
		WonbankAccountLink current = existing(Purpose.SALARY_RECEIVE);
		current.unlink(NOW.minusSeconds(10));
		WonbankAccountLink previousRole = existing(Purpose.SALARY_PAYMENT);
		when(accountLinks.findLockedByMemberIdAndPurpose(MEMBER, Purpose.SALARY_RECEIVE)).thenReturn(Optional.of(current));
		when(accountLinks.findByMemberIdOrderByPurposeAsc(MEMBER)).thenReturn(List.of(current, previousRole));
		MemberSalaryAccount salary = new MemberSalaryAccount(MEMBER, "020", accountCrypto.encrypt(MEMBER, "020", "123456"),
			"기존 이름", NOW.minusDays(1));
		when(accounts.findById(MEMBER)).thenReturn(Optional.of(salary));
		SalaryAccountResponse result = store().save(plan(8L), verified(NOW.plusMinutes(1)));
		assertThat(result.version()).isEqualTo(4L);
		assertThat(current.isConfigured()).isTrue();
		assertThat(current.getExpiresAt()).isEqualTo(NOW.plusMinutes(1));
		assertThat(previousRole.isConfigured()).isFalse();
		assertThat(previousRole.getUnlinkedAt()).isEqualTo(NOW);
		assertThat(salary.accountHolderName()).isEqualTo("인증 회원");
		assertThat(salary.createdAt()).isEqualTo(NOW.minusDays(1));
		verify(accountLinks, never()).save(any());
		verify(entityManager).refresh(salary, LockModeType.PESSIMISTIC_WRITE);
		verify(accounts).saveAndFlush(salary);
	}

	@ParameterizedTest
	@ValueSource(strings = {"role", "memberVersion", "linkId", "linkVersion", "bankLinkId", "account"})
	@DisplayName("외부 검증 이후 회원·회원 연결이 바뀌면 저장을 거절한다")
	void refusesChangedPlan(String changed) {
		WonbankAccountLinkPreparation plan = plan(null);
		WonbankAccountGrantVerificationResponse response = verified(null);
		switch (changed) {
			case "role" -> ReflectionTestUtils.setField(member, "role", "EMPLOYER");
			case "memberVersion" -> ReflectionTestUtils.setField(member, "salaryAccountVersion", 4L);
			case "linkId" -> ReflectionTestUtils.setField(memberLink, "id", LINK + 1);
			case "linkVersion" -> ReflectionTestUtils.setField(memberLink, "version", 5L);
			case "bankLinkId" -> ReflectionTestUtils.setField(memberLink, "wonbankLinkId", 8L);
			case "account" -> ReflectionTestUtils.setField(memberLink, "verifiedAccountRef", REQUEST);
			default -> throw new AssertionError(changed);
		}
		assertCode(() -> store().save(plan, response), "ACCOUNT_LINK_CONFLICT");
		verify(accounts, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("회원 잠금 이후 refresh로 바뀐 버전도 다시 확인한다")
	void checksRefreshedMember() {
		WonbankAccountLinkPreparation plan = plan(null);
		doAnswer(invocation -> { ReflectionTestUtils.setField(member, "salaryAccountVersion", 4L); return null; })
			.when(entityManager).refresh(member, LockModeType.PESSIMISTIC_WRITE);
		assertCode(() -> store().save(plan, verified(null)), "ACCOUNT_LINK_CONFLICT");
		verify(accounts, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("없는 회원·불명 역할·버전 한도·회원 연결 누락은 계좌 저장 전에 거절한다")
	void refusesUnavailableMember() {
		WonbankAccountLinkPreparation plan = plan(null);
		WonbankAccountGrantVerificationResponse response = verified(null);
		when(members.findByIdForSalaryAccountUpdate(MEMBER)).thenReturn(Optional.empty());
		assertCode(() -> store().save(plan, response), "ACCOUNT_LINK_CONFLICT");
		when(members.findByIdForSalaryAccountUpdate(MEMBER)).thenReturn(Optional.of(member));
		ReflectionTestUtils.setField(member, "role", "ADMIN");
		assertCode(() -> store().save(plan, response), "ACCOUNT_LINK_CONFLICT");
		ReflectionTestUtils.setField(member, "role", "WORKER");
		ReflectionTestUtils.setField(member, "salaryAccountVersion", Long.MAX_VALUE);
		assertCode(() -> store().save(plan(null), response), "ACCOUNT_VERSION_UNAVAILABLE");
		ReflectionTestUtils.setField(member, "salaryAccountVersion", 3L);
		when(memberLinks.findLockedByMemberId(MEMBER)).thenReturn(Optional.empty());
		assertCode(() -> store().save(plan, response), "ACCOUNT_LINK_CONFLICT");
	}

	@ParameterizedTest
	@ValueSource(strings = {"newlyCreated", "versionChanged", "memberLinkChanged", "deleted"})
	@DisplayName("동의 설정이 검증 중 생성·변경·삭제되면 과거 준비 결과로 덮어쓰지 않는다")
	void refusesChangedAccountLink(String changed) {
		WonbankAccountLink link = existing(Purpose.SALARY_RECEIVE);
		Long version = changed.equals("newlyCreated") ? null : changed.equals("versionChanged") ? 7L : 8L;
		if (changed.equals("memberLinkChanged")) ReflectionTestUtils.setField(link, "memberLinkId", LINK + 1);
		when(accountLinks.findLockedByMemberIdAndPurpose(MEMBER, Purpose.SALARY_RECEIVE))
			.thenReturn(changed.equals("deleted") ? Optional.empty() : Optional.of(link));
		assertCode(() -> store().save(plan(version), verified(null)), "ACCOUNT_LINK_CONFLICT");
		verify(accounts, never()).saveAndFlush(any());
	}

	@Test
	@DisplayName("외부 검증 때 유효했어도 저장 시각과 만료가 같아지면 저장하지 않는다")
	void refusesConsentThatExpiredWhileWaiting() {
		assertCode(() -> store().save(plan(null), verified(NOW)), "ACCOUNT_LINK_CONFLICT");
		verify(accountLinks, never()).save(any());
		assertThat(member.salaryAccountVersion()).isEqualTo(3L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"link", "externalMember", "account", "grant", "purpose"})
	@DisplayName("은행 응답이 준비한 회원·계좌·동의·목적과 다르면 잠금 전 거절한다")
	void refusesMismatchedResponse(String changed) {
		WonbankAccountGrantVerificationResponse response = new WonbankAccountGrantVerificationResponse(
			changed.equals("link") ? 8L : 7L, changed.equals("externalMember") ? "6" : "5", REQUEST,
			changed.equals("account") ? REQUEST : ACCOUNT, changed.equals("grant") ? REQUEST : GRANT,
			changed.equals("purpose") ? Purpose.SALARY_PAYMENT : Purpose.SALARY_RECEIVE, "v1", null,
			NOW.minusSeconds(1).atOffset(java.time.ZoneOffset.UTC));
		assertThatThrownBy(() -> store().save(plan(null), response)).isInstanceOf(IllegalArgumentException.class);
		verify(members, never()).findByIdForSalaryAccountUpdate(MEMBER);
	}

	@Test
	@DisplayName("계좌 저장 실패는 전파하고 후속 flush를 진행하지 않는다")
	void propagatesPersistenceFailure() {
		IllegalStateException failure = new IllegalStateException("synthetic-save-failure");
		doThrow(failure).when(accounts).saveAndFlush(any());
		assertThatThrownBy(() -> store().save(plan(null), verified(null))).isSameAs(failure);
		verify(accountLinks, never()).flush();
		verify(members, never()).flush();
	}

	private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable action, String code) {
		assertThatThrownBy(action).isInstanceOfSatisfying(WonbankAccountLinkException.class,
			error -> assertThat(error.getCode()).isEqualTo(code));
	}
}
