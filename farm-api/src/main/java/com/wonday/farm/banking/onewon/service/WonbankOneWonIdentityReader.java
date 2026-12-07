package com.wonday.farm.banking.onewon.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.onewon.dto.WonbankOneWonStartRequest;
import com.wonday.farm.member.identity.IdentityCrypto;
import com.wonday.farm.member.identity.IdentityType;
import com.wonday.farm.member.identity.NationalityType;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
public class WonbankOneWonIdentityReader {

	private final EntityManager entityManager;
	private final IdentityCrypto identityCrypto;

	// 호출 서비스가 회원 행을 잠근 트랜잭션 안에서 사용한다.
	@Transactional(propagation = Propagation.MANDATORY)
	public WonbankOneWonStartRequest read(long memberId, String bankCode, String accountNumber) {
		if (memberId <= 0) {
			throw new IllegalArgumentException("유효한 회원 ID가 필요합니다.");
		}

		// 요청 범위 영속성 컨텍스트의 이전 엔티티 값 대신 현재 DB 값을 읽는다.
		List<Object[]> rows = entityManager.createQuery("""
			select member.name,
			       member.phone,
			       member.role,
			       member.nationalityType,
			       member.identityType,
			       member.identityCiphertext,
			       member.identityHmac
			from Member member
			where member.id = :memberId
			""", Object[].class).setParameter("memberId", memberId).getResultList();

		if (rows.size() != 1) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인한 회원 정보를 확인할 수 없습니다.");
		}

		Object[] row = rows.getFirst();

		String role = (String)row[2];

		if (!"WORKER".equals(role) && !"EMPLOYER".equals(role)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "고용주와 근로자만 원뱅킹 인증을 진행할 수 있습니다.");
		}

		for (Object value : row) {
			if (value == null) {
				throw identityRequired();
			}
		}

		String name = (String)row[0];
		String phone = (String)row[1];

		NationalityType nationality;
		IdentityType identityType;

		try {
			nationality = NationalityType.valueOf((String)row[3]);
			identityType = IdentityType.valueOf((String)row[4]);
		} catch (IllegalArgumentException exception) {
			throw identityRequired();
		}

		if (identityType != nationality.identityType()) {
			throw identityRequired();
		}

		String ciphertext = (String)row[5];
		String storedHmac = (String)row[6];

		if (!storedHmac.matches("[0-9a-f]{64}")) {
			throw identityRequired();
		}

		String identityNumber = identityCrypto.decrypt(memberId, identityType, ciphertext);

		String actualHmac = identityCrypto.blindIndex(identityNumber);

		if (!MessageDigest.isEqual(storedHmac.getBytes(StandardCharsets.US_ASCII),
			actualHmac.getBytes(StandardCharsets.US_ASCII))) {
			throw identityRequired();
		}

		if (name.isBlank() || name.length() > 100 || !phone.matches("[0-9]{10,11}")) {

			throw identityRequired();
		}

		return new WonbankOneWonStartRequest(Long.toString(memberId), name, nationality, phone, identityNumber,
			bankCode, accountNumber);
	}

	private ResponseStatusException identityRequired() {
		return new ResponseStatusException(HttpStatus.CONFLICT, "전화번호와 암호화된 본인 식별정보 등록을 먼저 완료해 주세요.");
	}
}