package com.wonday.farm.banking.accountlink.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.accountlink.dto.WonbankSalaryAccountResponse;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink;
import com.wonday.farm.banking.accountlink.entity.WonbankAccountLink.Purpose;
import com.wonday.farm.member.MemberRole;

@DisplayName("급여 계좌 조회의 역할·해제·만료 경계 단위 테스트")
class WonbankSalaryAccountQueryServiceTest extends AccountLinkTestSupport {

	@BeforeEach
	void configureScalarMember() {
		when(proofs.getResultList()).thenReturn(List.<Object[]>of(new Object[] {"WORKER", 3L}));
	}

	private WonbankSalaryAccountQueryService service(Clock clock) {
		return new WonbankSalaryAccountQueryService(accountLinks, entityManager, clock);
	}

	@ParameterizedTest
	@EnumSource(MemberRole.class)
	@DisplayName("설정이 없는 회원도 현재 버전과 역할에 맞는 계좌 목적을 반환한다")
	void returnsUnconfiguredForBothRoles(MemberRole role) {
		when(proofs.getResultList()).thenReturn(List.<Object[]>of(new Object[] {role.name(), 3L}));
		WonbankSalaryAccountResponse result = service(CLOCK).findMine(MEMBER);
		assertThat(result.configured()).isFalse();
		assertThat(result.expired()).isFalse();
		assertThat(result.purpose()).isEqualTo(Purpose.forRole(role));
		assertThat(result.version()).isEqualTo(3L);
		assertThat(result.accountRef()).isNull();
		assertThat(result.grantRef()).isNull();
	}

	@Test
	@DisplayName("잠금 후 다시 읽은 설정이 해제됐다면 참조값을 노출하지 않는다")
	void observesRefreshedUnlink() {
		WonbankAccountLink link = existing(Purpose.SALARY_RECEIVE);
		when(accountLinks.findByMemberIdAndPurpose(MEMBER, Purpose.SALARY_RECEIVE)).thenReturn(Optional.of(link));
		doAnswer(invocation -> { link.unlink(NOW); return null; }).when(entityManager).refresh(link);
		WonbankSalaryAccountResponse result = service(CLOCK).findMine(MEMBER);
		assertThat(result.configured()).isFalse();
		assertThat(result.accountRef()).isNull();
		assertThat(result.grantRef()).isNull();
	}

	@ParameterizedTest
	@CsvSource({"-1000,false", "0,true", "1000,true"})
	@DisplayName("만료 직전은 유효하고 같은 시각부터 만료로 응답한다")
	void checksExpiryBoundary(long nanos, boolean expired) {
		WonbankAccountLink link = WonbankAccountLink.create(MEMBER, LINK, Purpose.SALARY_RECEIVE, ACCOUNT, GRANT, "v1",
			NOW, NOW.minusMinutes(1), NOW.minusMinutes(1));
		when(accountLinks.findByMemberIdAndPurpose(MEMBER, Purpose.SALARY_RECEIVE)).thenReturn(Optional.of(link));
		Clock clock = Clock.fixed(NOW.plusNanos(nanos).toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
		WonbankSalaryAccountResponse result = service(clock).findMine(MEMBER);
		assertThat(result.configured()).isTrue();
		assertThat(result.expired()).isEqualTo(expired);
		assertThat(result.accountRef()).isEqualTo(ACCOUNT);
		assertThat(result.grantRef()).isEqualTo(GRANT);
		assertThat(result.expiresAt()).isEqualTo(NOW.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
		assertThat(result.verifiedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
	}

	@Test
	@DisplayName("무기한 동의는 만료 시각 없이 현재 설정을 반환한다")
	void returnsNonexpiringSetting() {
		when(accountLinks.findByMemberIdAndPurpose(MEMBER, Purpose.SALARY_RECEIVE))
			.thenReturn(Optional.of(existing(Purpose.SALARY_RECEIVE)));
		WonbankSalaryAccountResponse result = service(CLOCK).findMine(MEMBER);
		assertThat(result.configured()).isTrue();
		assertThat(result.expired()).isFalse();
		assertThat(result.expiresAt()).isNull();
	}

	@Test
	@DisplayName("잘못된 회원 ID·없는 회원·허용되지 않은 역할은 조회를 거절한다")
	void refusesInvalidMember() {
		assertThatThrownBy(() -> service(CLOCK).findMine(0L)).isInstanceOf(IllegalArgumentException.class);
		when(proofs.getResultList()).thenReturn(List.of());
		assertStatus(401);
		when(proofs.getResultList()).thenReturn(List.<Object[]>of(new Object[] {"ADMIN", 3L}));
		assertStatus(403);
	}

	private void assertStatus(int status) {
		assertThatThrownBy(() -> service(CLOCK).findMine(MEMBER)).isInstanceOfSatisfying(ResponseStatusException.class,
			error -> assertThat(error.getStatusCode().value()).isEqualTo(status));
	}
}
