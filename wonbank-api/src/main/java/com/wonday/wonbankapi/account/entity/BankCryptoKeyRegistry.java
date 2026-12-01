package com.wonday.wonbankapi.account.entity;

import java.time.LocalDateTime;

import org.springframework.data.domain.Persistable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "bank_crypto_key_registry")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class BankCryptoKeyRegistry implements Persistable<String> {

	@Id
	@Column(name = "key_purpose", nullable = false, length = 64)
	private String keyPurpose;

	@Column(name = "verification_value", nullable = false, length = 64, columnDefinition = "char(64)")
	@Getter
	private String verificationValue;

	@Column(name = "created_at", nullable = false)
	private LocalDateTime createdAt;

	@Transient
	private boolean newEntity = true;

	public BankCryptoKeyRegistry(String keyPurpose, String verificationValue, LocalDateTime createdAt) {
		this.keyPurpose = keyPurpose;
		this.verificationValue = verificationValue;
		this.createdAt = createdAt;
	}

	@Override
	public String getId() {
		return keyPurpose;
	}

	@Override
	public boolean isNew() {
		return newEntity;
	}

	@PostLoad
	@PostPersist
	private void markNotNew() {
		this.newEntity = false;
	}
}