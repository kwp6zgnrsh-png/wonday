package com.wonday.insurance.banklink;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.insurance.banking.WonbankMemberLinkRequest;
import com.wonday.insurance.member.IdentityCipher;
import com.wonday.insurance.member.IdentityType;
import com.wonday.insurance.member.MemberRole;
import com.wonday.insurance.member.NationalityType;

import lombok.RequiredArgsConstructor;

/* kwp6zgnrsh */
@Service
@RequiredArgsConstructor
class WonbankMemberIdentityReader {

	private final WonbankMemberLinkRepository links;
	private final IdentityCipher identityCipher;

	@Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
	public WonbankMemberLinkRequest read(long memberId) {
		if (memberId <= 0) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "유효한 로그인 회원이 필요합니다.");
		}

		WonbankMemberSource source = links.findMemberSource(memberId)
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인 회원을 찾을 수 없습니다."));

		if (source.role() != MemberRole.WORKER) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "근로자 회원만 원뱅킹 고객을 연결할 수 있습니다.");
		}

		String phone = source.phone();
		NationalityType nationalityType = source.nationalityType();
		IdentityType identityType = source.identityType();
		String ciphertext = source.identityNumberCiphertext();

		if (phone == null || !phone.matches("[0-9]{10,11}") || nationalityType == null || identityType == null
			|| ciphertext == null || ciphertext.isBlank()) {
			throw incompleteInformation();
		}

		if (identityType != IdentityType.forNationality(nationalityType)) {
			throw incompleteInformation();
		}

		String identityNumber;

		try {
			identityNumber = identityCipher.decrypt(memberId, identityType, ciphertext);
		} catch (IllegalStateException exception) {
			throw new WonbankMemberLinkException(HttpStatus.INTERNAL_SERVER_ERROR, "MEMBER_IDENTITY_READ_FAILED",
				"저장된 본인확인 정보를 읽을 수 없습니다.");
		}

		try {
			return new WonbankMemberLinkRequest(Long.toString(memberId), source.name(), nationalityType, phone,
				identityNumber);
		} catch (IllegalArgumentException exception) {
			throw incompleteInformation();
		}
	}

	private WonbankMemberLinkException incompleteInformation() {
		return new WonbankMemberLinkException(HttpStatus.CONFLICT, "MEMBER_IDENTITY_INCOMPLETE",
			"원뱅킹 연결에 필요한 본인확인 정보를 먼저 보완해 주세요.");
	}
}