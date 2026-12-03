package com.wonday.wonbankapi.customer.entity;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "bank_customer")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BankCustomer {

	public enum CustomerType {
		INDIVIDUAL, CORPORATE, SYSTEM
	}

	public enum CustomerStatus {
		ACTIVE, SUSPENDED, CLOSED
	}

	public enum NationalityType {
		DOMESTIC, FOREIGN
	}

	public enum IdentityType {
		RESIDENT_REGISTRATION_NUMBER, FOREIGN_REGISTRATION_NUMBER
	}

	public enum CustomerRole {
		CUSTOMER, ADMIN
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Getter
	private Long id;

	@Column(name = "customer_ref", nullable = false, unique = true, length = 36)
	@Getter
	private String customerRef;

	@Column(name = "login_id", nullable = false, unique = true, length = 100)
	@Getter
	private String loginId;

	@Column(name = "password_hash", nullable = false, length = 255)
	private String passwordHash;

	@Enumerated(EnumType.STRING)
	@Column(name = "customer_type", nullable = false, length = 16)
	@Getter
	private CustomerType customerType;

	@Column(nullable = false, length = 100)
	@Getter
	private String name;

	@Column(length = 32)
	@Getter
	private String phone;

	@Enumerated(EnumType.STRING)
	@Column(name = "nationality_type", length = 16)
	@Getter
	private NationalityType nationalityType;

	@Enumerated(EnumType.STRING)
	@Column(name = "identity_type", length = 32)
	@Getter
	private IdentityType identityType;

	@Column(name = "identity_ciphertext", length = 512)
	private String identityCiphertext;

	@Column(name = "identity_hmac", length = 64, columnDefinition = "char(64)")
	private String identityHmac;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	@Getter
	private CustomerStatus status;

	@Column(name = "created_at", nullable = false)
	private LocalDateTime createdAt;

	@Column(name = "updated_at", nullable = false)
	private LocalDateTime updatedAt;

	@Enumerated(EnumType.STRING)
	@Column(name = "customer_role", nullable = false, length = 16)
	@Getter
	private CustomerRole customerRole = CustomerRole.CUSTOMER;

	public BankCustomer(String loginId, String passwordHash, String name, String phone, NationalityType nationalityType,
		LocalDateTime nowUtc) {
		this.customerRef = UUID.randomUUID().toString();
		this.loginId = loginId;
		this.passwordHash = passwordHash;
		this.customerType = CustomerType.INDIVIDUAL;
		this.name = name;
		this.phone = phone;
		this.nationalityType = nationalityType;
		this.identityType = nationalityType == null ? null : switch (nationalityType) {
			case DOMESTIC -> IdentityType.RESIDENT_REGISTRATION_NUMBER;
			case FOREIGN -> IdentityType.FOREIGN_REGISTRATION_NUMBER;
		};
		this.status = CustomerStatus.ACTIVE;
		this.createdAt = nowUtc;
		this.updatedAt = nowUtc;
	}

	// 다음 로그인 구현에서 비밀번호 검증에 사용한다.
	public String passwordHash() {
		return passwordHash;
	}

	public void registerIdentity(String ciphertext, String hmac, LocalDateTime nowUtc) {
		if (identityType == null) {
			throw new IllegalStateException("식별번호 종류가 설정되어 있지 않습니다.");
		}

		if (identityCiphertext != null || identityHmac != null) {
			throw new IllegalStateException("이미 식별번호가 등록되어 있습니다.");
		}

		if (ciphertext == null || ciphertext.isBlank() || ciphertext.length() > 512) {
			throw new IllegalArgumentException("유효한 식별번호 암호문이 필요합니다.");
		}

		if (hmac == null || !hmac.matches("[0-9a-f]{64}")) {
			throw new IllegalArgumentException("유효한 식별번호 검색값이 필요합니다.");
		}

		if (nowUtc == null || nowUtc.isBefore(updatedAt)) {
			throw new IllegalArgumentException("식별번호 등록 시각이 올바르지 않습니다.");
		}

		this.identityCiphertext = ciphertext;
		this.identityHmac = hmac;
		this.updatedAt = nowUtc;
	}

	public static BankCustomer createCorporateCustomer(String loginId, String passwordHash, String name, String phone,
		LocalDateTime nowUtc) {
		if (loginId == null || !loginId.matches("[A-Za-z0-9._-]{4,12}")) {
			throw new IllegalArgumentException("로그인 ID는 영문·숫자·마침표·밑줄·하이픈 4~12자여야 합니다.");
		}

		if (passwordHash == null || passwordHash.isBlank() || passwordHash.length() > 255) {
			throw new IllegalArgumentException("유효한 비밀번호 해시가 필요합니다.");
		}

		String normalizedName = name == null ? "" : name.strip();

		if (normalizedName.isEmpty() || normalizedName.length() > 100) {
			throw new IllegalArgumentException("고객 이름은 1~100자여야 합니다.");
		}

		if (phone == null || !phone.matches("[0-9]{10,11}")) {
			throw new IllegalArgumentException("전화번호는 숫자 10~11자리여야 합니다.");
		}

		LocalDateTime createdAt = Objects.requireNonNull(nowUtc, "생성 시각이 필요합니다.").truncatedTo(ChronoUnit.MICROS);

		BankCustomer customer = new BankCustomer(loginId, passwordHash, normalizedName, phone, null, createdAt);

		customer.customerType = CustomerType.CORPORATE;

		return customer;
	}

	public boolean hasRegisteredIdentity() {
		return identityCiphertext != null && identityHmac != null;
	}
}