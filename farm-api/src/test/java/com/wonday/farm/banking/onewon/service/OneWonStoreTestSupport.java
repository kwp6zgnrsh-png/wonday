package com.wonday.farm.banking.onewon.service;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_SELF;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;

import com.wonday.farm.banking.config.WonbankProperties;
import com.wonday.farm.banking.memberlink.repository.WonbankMemberLinkRepository;
import com.wonday.farm.banking.onewon.crypto.WonbankOneWonRequestCrypto;
import com.wonday.farm.banking.onewon.crypto.WonbankOneWonRequestFingerprint;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartResponse;
import com.wonday.farm.banking.onewon.entity.WonbankOneWonVerification;
import com.wonday.farm.banking.onewon.repository.WonbankOneWonVerificationRepository;
import com.wonday.farm.member.identity.NationalityType;
import com.wonday.farm.member.identity.testsupport.IdentityTestKeys;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import tools.jackson.databind.ObjectMapper;

// 엔티티와 암호화는 실제 객체다. DB 잠금·트랜잭션 롤백 자체는 기존 MySQL 통합 테스트가 검증한다.
abstract class OneWonStoreTestSupport {

	static final long MEMBER = 5L;
	static final String REQUEST = "aaaaaaaa-1111-4111-8111-111111111111";
	static final String VERIFICATION = "bbbbbbbb-2222-4222-8222-222222222222";
	static final String ACCOUNT = "cccccccc-3333-4333-8333-333333333333";
	static final String CONFIRMATION = "dddddddd-4444-4444-8444-444444444444";
	static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 7, 3, 0, 0, 123456000);
	static final Clock CLOCK = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.ofHours(9));
	final WonbankOneWonVerificationRepository verifications = mock(WonbankOneWonVerificationRepository.class);
	final WonbankMemberLinkRepository memberLinks = mock(WonbankMemberLinkRepository.class);
	final WonbankOneWonIdentityReader identities = mock(WonbankOneWonIdentityReader.class);
	final EntityManager entityManager = mock(EntityManager.class);
	final WonbankProperties properties = new WonbankProperties(false, null, null, null, null);
	final WonbankOneWonRequestCrypto crypto = new WonbankOneWonRequestCrypto(properties,
		IdentityTestKeys.ENCRYPTION_KEY, new ObjectMapper());
	final WonbankOneWonRequestFingerprint fingerprints = new WonbankOneWonRequestFingerprint(properties,
		IdentityTestKeys.HMAC_KEY);
	@SuppressWarnings("unchecked")
	final TypedQuery<Object> memberQuery = mock(TypedQuery.class, RETURNS_SELF);
	@SuppressWarnings("unchecked")
	final TypedQuery<String> roleQuery = mock(TypedQuery.class, RETURNS_SELF);

	@BeforeEach
	void configureMemberLock() {
		when(entityManager.createQuery(anyString(), eq(Object.class))).thenReturn(memberQuery);
		when(entityManager.createQuery(anyString(), eq(String.class))).thenReturn(roleQuery);
		when(memberQuery.getResultList()).thenReturn(List.of(new Object()));
		when(roleQuery.getSingleResult()).thenReturn("WORKER");
	}

	WonbankOneWonStartRequest input() {
		return new WonbankOneWonStartRequest("5", "인증 회원", NationalityType.DOMESTIC, "01012345678",
			IdentityTestKeys.NUMBER, "020", "1002-123-456789");
	}

	WonbankOneWonVerification starting() {
		WonbankOneWonVerification value = WonbankOneWonVerification.create(MEMBER, REQUEST, "one-won-start:" + REQUEST,
			fingerprints.fingerprint(input()), NOW.minusMinutes(1));
		value.attachStartRequestSnapshot(crypto.encrypt(MEMBER, REQUEST, input()));
		return value;
	}

	WonbankOneWonVerification pending() {
		WonbankOneWonVerification value = starting();
		value.recordStarted(startResponse(), NOW.minusSeconds(10));
		return value;
	}

	WonbankOneWonStartResponse startResponse() {
		return new WonbankOneWonStartResponse(VERIFICATION, "PENDING", NOW.minusMinutes(1).atOffset(ZoneOffset.UTC),
			NOW.plusMinutes(9).atOffset(ZoneOffset.UTC));
	}

	WonbankOneWonConfirmResponse confirmedResponse() {
		return new WonbankOneWonConfirmResponse(VERIFICATION, "VERIFIED", 7L, ACCOUNT,
			NOW.minusSeconds(5).atOffset(ZoneOffset.UTC));
	}

	void find(WonbankOneWonVerification value) {
		when(verifications.findLockedByMemberIdAndRequestRef(MEMBER, REQUEST)).thenReturn(Optional.of(value));
	}
}
