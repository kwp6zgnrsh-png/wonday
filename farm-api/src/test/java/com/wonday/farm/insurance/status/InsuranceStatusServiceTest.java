package com.wonday.farm.insurance.status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.util.Optional;

import com.wonday.farm.member.Member;
import com.wonday.farm.member.MemberRepository;
import com.wonday.farm.member.MemberRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

// 서비스 단위: DB 역할 확인 뒤에만 원격 조회한다. 실제 DB·트랜잭션·보험 서버는 사용하지 않는다.
@DisplayName("InsuranceStatusService 근로자 확인 후 보험 상태 조회")
class InsuranceStatusServiceTest {
	private final MemberRepository members = mock(MemberRepository.class);
	private final InsuranceStatusClient client = mock(InsuranceStatusClient.class);
	private final InsuranceStatusService service = new InsuranceStatusService(members, client);

	@ParameterizedTest(name = "{0}")
	@EnumSource(InsuranceEnrollmentStatus.class)
	@DisplayName("현재 DB 회원이 WORKER이면 principal과 같은 회원 ID로 조회하고 상태를 그대로 반환")
	void workerStatusUnchanged(InsuranceEnrollmentStatus status) {
		given(members.findById(7L)).willReturn(Optional.of(member(7L, MemberRole.WORKER)));
		given(client.find(7L)).willReturn(status);

		assertThat(service.findMine(7L)).isSameAs(status);
		verify(client).find(7L);
		verifyNoMoreInteractions(client);
	}

	@Test
	@DisplayName("회원이 없으면 접근 거절, 원격 호출 없음")
	void missingMember() {
		given(members.findById(7L)).willReturn(Optional.empty());

		assertThatThrownBy(() -> service.findMine(7L)).isInstanceOf(AccessDeniedException.class);
		verifyNoInteractions(client);
	}

	@Test
	@DisplayName("고용주이면 접근 거절, 원격 호출 없음")
	void employerDenied() {
		given(members.findById(8L)).willReturn(Optional.of(member(8L, MemberRole.EMPLOYER)));

		assertThatThrownBy(() -> service.findMine(8L)).isInstanceOf(AccessDeniedException.class);
		verifyNoInteractions(client);
	}

	@Test
	@DisplayName("DB의 알 수 없는 역할 문자열은 WORKER로 보지 않고 거절, 원격 호출 없음")
	void unknownRoleDenied() {
		Member member = member(9L, MemberRole.WORKER);
		ReflectionTestUtils.setField(member, "role", "ADMIN");
		given(members.findById(9L)).willReturn(Optional.of(member));

		assertThatThrownBy(() -> service.findMine(9L)).isInstanceOf(AccessDeniedException.class);
		verifyNoInteractions(client);
	}

	@Test
	@DisplayName("회원 조회 DB 오류는 그대로 전파하고 원격 호출하지 않음")
	void memberLookupFailure() {
		given(members.findById(7L)).willThrow(new DataAccessResourceFailureException("db down"));

		assertThatThrownBy(() -> service.findMine(7L)).isInstanceOf(DataAccessResourceFailureException.class);
		verify(client, never()).find(anyLong());
	}

	@Test
	@DisplayName("원격 조회 실패를 NOT_INSURED 등 정상 상태로 바꾸지 않고 그대로 전파")
	void remoteFailurePropagates() {
		given(members.findById(7L)).willReturn(Optional.of(member(7L, MemberRole.WORKER)));
		given(client.find(7L)).willThrow(new InsuranceStatusException());

		assertThatThrownBy(() -> service.findMine(7L)).isInstanceOf(InsuranceStatusException.class);
	}

	private static Member member(long id, MemberRole role) {
		Member member = new Member(role == MemberRole.WORKER ? "worker" : "employer", "{bcrypt}hash",
			role == MemberRole.WORKER ? "근로자" : "고용주", "01012345678", role);
		ReflectionTestUtils.setField(member, "id", id);
		return member;
	}
}
