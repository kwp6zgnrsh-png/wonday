package com.wonday.farm.banking.memberlink.entity;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.wonday.farm.banking.onewon.dto.WonbankOneWonConfirmResponse;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Entity
@Table(name = "wonbank_member_link")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WonbankMemberLink {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "member_id", nullable = false, updatable = false)
	private long memberId;

	@Column(name = "wonbank_link_id", nullable = false, updatable = false)
	private long wonbankLinkId;

	@Column(name = "verified_account_ref", nullable = false, length = 36)
	private String verifiedAccountRef;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "linked_at", nullable = false, updatable = false)
	private LocalDateTime linkedAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "last_verified_at", nullable = false)
	private LocalDateTime lastVerifiedAt;

	@Version
	@Column(nullable = false)
	private long version;

	public static WonbankMemberLink create(long memberId, WonbankOneWonConfirmResponse response) {
		if (memberId <= 0) {
			throw new IllegalArgumentException("유효한 농업 회원 ID가 필요합니다.");
		}

		Objects.requireNonNull(response, "인증 완료 결과가 필요합니다.");

		LocalDateTime verified = verifiedTime(response);

		WonbankMemberLink link = new WonbankMemberLink();

		link.memberId = memberId;
		link.wonbankLinkId = response.linkId();
		link.verifiedAccountRef = response.accountRef();
		link.linkedAt = verified;
		link.lastVerifiedAt = verified;

		return link;
	}

	public void recordReverified(WonbankOneWonConfirmResponse response) {
		Objects.requireNonNull(response, "인증 완료 결과가 필요합니다.");

		if (wonbankLinkId != response.linkId()) {
			throw new IllegalStateException("기존 원뱅킹 회원 연결과 다릅니다. 연결 변경 절차가 필요합니다.");
		}

		LocalDateTime verified = verifiedTime(response);

		// 늦게 도착한 과거 인증 결과가 최신 계좌를 덮어쓰지 않는다.
		if (verified.isBefore(lastVerifiedAt)) {
			return;
		}

		if (verified.equals(lastVerifiedAt)) {
			if (!verifiedAccountRef.equals(response.accountRef())) {
				throw new IllegalStateException("같은 시각의 인증 결과가 서로 다릅니다.");
			}

			return;
		}

		verifiedAccountRef = response.accountRef();
		lastVerifiedAt = verified;
	}

	private static LocalDateTime verifiedTime(WonbankOneWonConfirmResponse response) {
		LocalDateTime value = response.verifiedAt()
			.withOffsetSameInstant(ZoneOffset.UTC)
			.toLocalDateTime()
			.truncatedTo(ChronoUnit.MICROS);

		if (value.getYear() < 1000 || value.getYear() > 9999) {
			throw new IllegalArgumentException("인증 시각이 DB 저장 범위를 벗어났습니다.");
		}

		return value;
	}

	@Override
	public String toString() {
		return "WonbankMemberLink[REDACTED]";
	}
}