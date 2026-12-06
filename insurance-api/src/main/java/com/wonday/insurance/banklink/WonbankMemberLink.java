package com.wonday.insurance.banklink;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.wonday.insurance.banking.WonbankMemberLinkResponse;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/* kwp6zgnrsh */
@Entity
@Table(name = "wonbank_member_link")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
class WonbankMemberLink {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "member_id", nullable = false)
	private long memberId;

	@Column(name = "wonbank_link_id", nullable = false)
	private long wonbankLinkId;

	@Column(name = "wonbank_customer_ref", nullable = false, length = 36)
	private String wonbankCustomerRef;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "linked_at", nullable = false)
	private LocalDateTime linkedAt;

	@JdbcTypeCode(SqlTypes.LOCAL_DATE_TIME)
	@Column(name = "last_verified_at", nullable = false)
	private LocalDateTime lastVerifiedAt;

	static WonbankMemberLink confirmed(long memberId, WonbankMemberLinkResponse response, LocalDateTime nowUtc) {
		validateOwner(memberId, response);

		LocalDateTime confirmedAt = normalizeTime(nowUtc);

		WonbankMemberLink link = new WonbankMemberLink();

		link.memberId = memberId;
		link.wonbankLinkId = response.linkId();
		link.wonbankCustomerRef = response.customerRef();
		link.linkedAt = confirmedAt;
		link.lastVerifiedAt = confirmedAt;

		return link;
	}

	void confirmAgain(WonbankMemberLinkResponse response, LocalDateTime nowUtc) {
		validateOwner(memberId, response);

		if (wonbankLinkId != response.linkId() || !wonbankCustomerRef.equals(response.customerRef())) {
			throw new IllegalStateException("기존과 다른 원뱅킹 연결로 자동 교체할 수 없습니다.");
		}

		LocalDateTime verifiedAt = normalizeTime(nowUtc);

		// 시스템 시계가 뒤로 조정돼도 확인 시각을 되돌리지 않는다.
		if (verifiedAt.isAfter(lastVerifiedAt)) {
			lastVerifiedAt = verifiedAt;
		}
	}

	private static void validateOwner(long memberId, WonbankMemberLinkResponse response) {
		if (memberId <= 0) {
			throw new IllegalArgumentException("유효한 보험 회원 ID가 필요합니다.");
		}

		Objects.requireNonNull(response, "원뱅킹 회원 연결 응답이 필요합니다.");

		if (!Long.toString(memberId).equals(response.externalMemberId())) {
			throw new IllegalArgumentException("보험 회원과 원뱅킹 연결 응답의 회원이 다릅니다.");
		}
	}

	private static LocalDateTime normalizeTime(LocalDateTime nowUtc) {
		return Objects.requireNonNull(nowUtc, "연결 확인 시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);
	}
}