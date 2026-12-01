package com.wonday.wonbankapi.customer.entity;

import java.time.LocalDateTime;
import java.util.UUID;

import jakarta.persistence.*;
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
		RESIDENT_REGISTRATION_NUMBER,
		FOREIGN_REGISTRATION_NUMBER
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

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	@Getter
	private CustomerStatus status;

	@Column(name = "created_at", nullable = false)
	private LocalDateTime createdAt;

	@Column(name = "updated_at", nullable = false)
	private LocalDateTime updatedAt;

	public BankCustomer(String loginId, String passwordHash, String name, String phone, NationalityType nationalityType,
		LocalDateTime nowUtc) {
		this.customerRef = UUID.randomUUID().toString();
		this.loginId = loginId;
		this.passwordHash = passwordHash;
		this.customerType = CustomerType.INDIVIDUAL;
		this.name = name;
		this.phone = phone;
		this.nationalityType = nationalityType;
		this.identityType = nationalityType == null ? null
			: switch (nationalityType) {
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
}