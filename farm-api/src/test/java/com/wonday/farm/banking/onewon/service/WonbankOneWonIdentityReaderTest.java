package com.wonday.farm.banking.onewon.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.member.identity.IdentityCrypto;
import com.wonday.farm.member.identity.IdentityCryptoUnavailableException;
import com.wonday.farm.member.identity.NationalityType;
import com.wonday.farm.member.identity.StoredIdentity;
import com.wonday.farm.member.identity.testsupport.IdentityTestKeys;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

@DisplayName("1원 인증 식별정보 리더의 현재 DB 값과 암호화 근거 검증 단위 테스트")
class WonbankOneWonIdentityReaderTest {

	private final EntityManager entityManager = mock(EntityManager.class);
	@SuppressWarnings("unchecked")
	private final TypedQuery<Object[]> query = mock(TypedQuery.class, RETURNS_SELF);
	private final IdentityCrypto crypto = IdentityTestKeys.crypto();
	private final WonbankOneWonIdentityReader reader = new WonbankOneWonIdentityReader(entityManager, crypto);

	@ParameterizedTest
	@CsvSource({"WORKER,DOMESTIC", "EMPLOYER,DOMESTIC", "WORKER,FOREIGN", "EMPLOYER,FOREIGN"})
	@DisplayName("현재 DB 스칼라 값과 회원에 결합된 암호문을 검증해 인증 요청을 만든다")
	void readsVerifiedIdentity(String role, NationalityType nationality) {
		Object[] row = identity(role, nationality);
		rows(List.<Object[]>of(row));
		WonbankOneWonStartRequest result = reader.read(5L, "020", "1002123456789");
		assertThat(result.name()).isEqualTo("인증 회원");
		assertThat(result.phone()).isEqualTo("01012345678");
		assertThat(result.externalMemberId()).isEqualTo("5");
		assertThat(result.nationalityType()).isEqualTo(nationality);
		assertThat(result.identityNumber()).isEqualTo(IdentityTestKeys.NUMBER);
		assertThat(result.bankCode()).isEqualTo("020");
		verify(query).setParameter("memberId", 5L);
		verify(entityManager).createQuery(anyString(), eq(Object[].class));
	}

	@ParameterizedTest
	@ValueSource(ints = {0, 1, 3, 4, 5, 6})
	@DisplayName("식별정보 필드가 하나라도 없으면 인증 요청을 만들지 않는다")
	void refusesMissingFields(int index) {
		Object[] row = identity("WORKER", NationalityType.DOMESTIC);
		row[index] = null;
		rows(List.<Object[]>of(row));
		assertStatus(409);
	}

	@ParameterizedTest
	@CsvSource({"3,UNKNOWN", "4,UNKNOWN", "4,FOREIGN_REGISTRATION_NUMBER", "6,not-a-hmac",
		"6,AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA", "0,' '", "1,010-1234-5678"})
	@DisplayName("국적·식별종류·HMAC·이름·전화 형식 오류를 본인확인 완료로 취급하지 않는다")
	void refusesInvalidIdentity(int index, String value) {
		Object[] row = identity("WORKER", NationalityType.DOMESTIC);
		row[index] = value;
		rows(List.<Object[]>of(row));
		assertStatus(409);
	}

	@Test
	@DisplayName("복호화 번호와 저장 HMAC이 다르면 인증 요청을 만들지 않는다")
	void refusesMismatchedHmac() {
		Object[] row = identity("WORKER", NationalityType.DOMESTIC);
		row[6] = crypto.blindIndex(IdentityTestKeys.OTHER_NUMBER);
		rows(List.<Object[]>of(row));
		assertStatus(409);
	}

	@Test
	@DisplayName("다른 회원에 결합된 암호문은 재사용할 수 없다")
	void refusesAnotherMembersCiphertext() {
		Object[] row = identity("WORKER", NationalityType.DOMESTIC);
		row[5] = crypto.protect(6L, NationalityType.DOMESTIC, IdentityTestKeys.NUMBER).ciphertext();
		rows(List.<Object[]>of(row));
		assertThatThrownBy(() -> reader.read(5L, "020", "1002123456789"))
			.isInstanceOf(IdentityCryptoUnavailableException.class);
	}

	@Test
	@DisplayName("없는 회원과 허용하지 않는 역할은 서로 다른 상태로 거절한다")
	void refusesMissingMemberAndRole() {
		rows(List.of());
		assertStatus(401);
		rows(List.<Object[]>of(identity("ADMIN", NationalityType.DOMESTIC)));
		assertStatus(403);
	}

	@Test
	@DisplayName("양수가 아닌 회원 ID는 DB를 읽지 않는다")
	void refusesInvalidMemberId() {
		assertThatThrownBy(() -> reader.read(0L, "020", "1002123456789")).isInstanceOf(IllegalArgumentException.class);
		verifyNoInteractions(entityManager);
	}

	private Object[] identity(String role, NationalityType nationality) {
		StoredIdentity identity = crypto.protect(5L, nationality, IdentityTestKeys.NUMBER);
		return new Object[] {"인증 회원", "01012345678", role, nationality.name(), identity.identityType().name(),
			identity.ciphertext(), identity.hmac()};
	}

	private void rows(List<Object[]> rows) {
		when(entityManager.createQuery(anyString(), eq(Object[].class))).thenReturn(query);
		when(query.getResultList()).thenReturn(rows);
	}

	private void assertStatus(int status) {
		assertThatThrownBy(() -> reader.read(5L, "020", "1002123456789"))
			.isInstanceOfSatisfying(ResponseStatusException.class, error -> assertThat(error.getStatusCode().value()).isEqualTo(status));
	}
}
