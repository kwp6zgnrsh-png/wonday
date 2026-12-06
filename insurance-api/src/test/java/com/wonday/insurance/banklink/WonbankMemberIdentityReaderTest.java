package com.wonday.insurance.banklink;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banking.WonbankMemberLinkRequest;
import com.wonday.insurance.member.IdentityCipher;
import com.wonday.insurance.member.IdentityType;
import com.wonday.insurance.member.MemberRole;
import com.wonday.insurance.member.NationalityType;

/* kwp6zgnrsh */
@ExtendWith(MockitoExtension.class)
@DisplayName("원뱅킹 연결용 보험 회원 정보 조회 단위 테스트")
class WonbankMemberIdentityReaderTest {

	private static final long MEMBER_ID = 123L;

	private static final String PHONE = "01000000000";

	// 실제 식별번호나 암호문이 아닌 테스트용 합성 값.
	private static final String IDENTITY_NUMBER = "0000000000000";
	private static final String CIPHERTEXT = "v1:test-ciphertext";

	@Mock
	private WonbankMemberLinkRepository links;

	@Mock
	private IdentityCipher identityCipher;

	private WonbankMemberIdentityReader reader;

	@BeforeEach
	void setUp() {
		reader = new WonbankMemberIdentityReader(links, identityCipher);
	}

	@ParameterizedTest(name = "국적 구분={0}")
	@EnumSource(NationalityType.class)
	@DisplayName("저장된 내외국인 구분에 맞게 복호화하고 연결 요청을 구성한다")
	void buildsRequestFromStoredInformation(NationalityType nationality) {
		IdentityType identityType = IdentityType.forNationality(nationality);

		WonbankMemberSource source = source(PHONE, nationality, identityType, CIPHERTEXT);

		when(links.findMemberSource(MEMBER_ID)).thenReturn(Optional.of(source));

		when(identityCipher.decrypt(MEMBER_ID, identityType, CIPHERTEXT)).thenReturn(IDENTITY_NUMBER);

		WonbankMemberLinkRequest request = reader.read(MEMBER_ID);

		assertThat(request.externalMemberId()).isEqualTo("123");
		assertThat(request.name()).isEqualTo("테스트 회원");
		assertThat(request.phone()).isEqualTo(PHONE);
		assertThat(request.nationalityType()).isEqualTo(nationality);
		assertThat(request.identityNumber()).isEqualTo(IDENTITY_NUMBER);

		verify(identityCipher).decrypt(MEMBER_ID, identityType, CIPHERTEXT);
	}

	@ParameterizedTest(name = "잘못된 회원 ID={0}")
	@ValueSource(longs = {0L, -1L})
	@DisplayName("유효하지 않은 회원 ID는 DB 조회 전에 401로 거절한다")
	void rejectsInvalidMemberId(long memberId) {
		assertThatThrownBy(() -> reader.read(memberId)).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(401));

		verifyNoInteractions(links, identityCipher);
	}

	@Test
	@DisplayName("존재하지 않는 회원은 401로 거절한다")
	void rejectsMissingMember() {
		when(links.findMemberSource(MEMBER_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> reader.read(MEMBER_ID)).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(401));

		verifyNoInteractions(identityCipher);
	}

	@ParameterizedTest(name = "회원 역할={0}")
	@EnumSource(value = MemberRole.class, names = {"ADMIN", "DEMO_ADMIN"})
	@DisplayName("근로자가 아닌 회원은 복호화 전에 403으로 거절한다")
	void rejectsNonWorker(MemberRole role) {
		WonbankMemberSource source = new WonbankMemberSource(MEMBER_ID, "테스트 회원", role, PHONE, NationalityType.DOMESTIC,
			IdentityType.RESIDENT_REGISTRATION_NUMBER, CIPHERTEXT);

		when(links.findMemberSource(MEMBER_ID)).thenReturn(Optional.of(source));

		assertThatThrownBy(() -> reader.read(MEMBER_ID)).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(403));

		verifyNoInteractions(identityCipher);
	}

	@ParameterizedTest(name = "부족한 정보={0}")
	@ValueSource(strings = {"전화번호 없음", "잘못된 전화번호", "국적 구분 없음", "식별번호 종류 없음", "암호문 없음", "빈 암호문", "국적과 식별번호 종류 불일치"})
	@DisplayName("저장된 본인확인 정보가 불완전하면 복호화 전에 409로 거절한다")
	void rejectsIncompleteInformation(String scenario) {
		String phone = PHONE;
		NationalityType nationality = NationalityType.DOMESTIC;
		IdentityType identityType = IdentityType.RESIDENT_REGISTRATION_NUMBER;
		String ciphertext = CIPHERTEXT;

		switch (scenario) {
			case "전화번호 없음" -> phone = null;
			case "잘못된 전화번호" -> phone = "010-0000-0000";
			case "국적 구분 없음" -> nationality = null;
			case "식별번호 종류 없음" -> identityType = null;
			case "암호문 없음" -> ciphertext = null;
			case "빈 암호문" -> ciphertext = " ";
			case "국적과 식별번호 종류 불일치" -> identityType = IdentityType.FOREIGN_REGISTRATION_NUMBER;
			default -> throw new IllegalArgumentException(scenario);
		}

		when(links.findMemberSource(MEMBER_ID)).thenReturn(
			Optional.of(source(phone, nationality, identityType, ciphertext)));

		assertIncompleteInformation();

		verifyNoInteractions(identityCipher);
	}

	@Test
	@DisplayName("복호화 실패를 회원 정보 불일치로 숨기지 않는다")
	void reportsDecryptionFailure() {
		stubDomesticSource();

		when(identityCipher.decrypt(MEMBER_ID, IdentityType.RESIDENT_REGISTRATION_NUMBER, CIPHERTEXT)).thenThrow(
			new IllegalStateException("Identity decryption failed"));

		assertThatThrownBy(() -> reader.read(MEMBER_ID)).isInstanceOfSatisfying(WonbankMemberLinkException.class,
			exception -> {
				assertThat(exception.getStatus().value()).isEqualTo(500);
				assertThat(exception.getCode()).isEqualTo("MEMBER_IDENTITY_READ_FAILED");
				assertThat(exception.getCause()).isNull();
				assertThat(exception.getMessage()).doesNotContain(CIPHERTEXT, IDENTITY_NUMBER);
			});
	}

	@Test
	@DisplayName("복호화한 식별번호 형식이 잘못되면 연결 요청을 만들지 않는다")
	void rejectsMalformedDecryptedIdentity() {
		stubDomesticSource();

		when(identityCipher.decrypt(MEMBER_ID, IdentityType.RESIDENT_REGISTRATION_NUMBER, CIPHERTEXT)).thenReturn(
			"invalid");

		assertIncompleteInformation();
	}

	@Test
	@DisplayName("저장된 이름이 비어 있으면 연결 요청을 만들지 않는다")
	void rejectsBlankName() {
		WonbankMemberSource source = new WonbankMemberSource(MEMBER_ID, " ", MemberRole.WORKER, PHONE,
			NationalityType.DOMESTIC, IdentityType.RESIDENT_REGISTRATION_NUMBER, CIPHERTEXT);

		when(links.findMemberSource(MEMBER_ID)).thenReturn(Optional.of(source));

		when(identityCipher.decrypt(MEMBER_ID, IdentityType.RESIDENT_REGISTRATION_NUMBER, CIPHERTEXT)).thenReturn(
			IDENTITY_NUMBER);

		assertIncompleteInformation();
	}

	@Test
	@DisplayName("회원 조회 DTO의 문자열 표현에 개인정보를 노출하지 않는다")
	void redactsSource() {
		WonbankMemberSource source = source(PHONE, NationalityType.DOMESTIC, IdentityType.RESIDENT_REGISTRATION_NUMBER,
			CIPHERTEXT);

		assertThat(source.toString()).doesNotContain("테스트 회원", PHONE, CIPHERTEXT);
	}

	private void stubDomesticSource() {
		when(links.findMemberSource(MEMBER_ID)).thenReturn(Optional.of(
			source(PHONE, NationalityType.DOMESTIC, IdentityType.RESIDENT_REGISTRATION_NUMBER, CIPHERTEXT)));
	}

	private void assertIncompleteInformation() {
		assertThatThrownBy(() -> reader.read(MEMBER_ID)).isInstanceOfSatisfying(WonbankMemberLinkException.class,
			exception -> {
				assertThat(exception.getStatus().value()).isEqualTo(409);
				assertThat(exception.getCode()).isEqualTo("MEMBER_IDENTITY_INCOMPLETE");
			});
	}

	private WonbankMemberSource source(@Nullable String phone, @Nullable NationalityType nationality,
		@Nullable IdentityType identityType, @Nullable String ciphertext) {
		return new WonbankMemberSource(MEMBER_ID, "테스트 회원", MemberRole.WORKER, phone, nationality, identityType,
			ciphertext);
	}
}