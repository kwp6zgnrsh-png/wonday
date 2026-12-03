package com.wonday.wonbankapi.idempotency.entity;

import java.time.LocalDateTime;
import java.util.Objects;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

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
@Table(name = "idempotency_request")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class IdempotencyRequest {

	public enum ClientService {
		WONBANK, FARM, INSURANCE
	}

	public enum Status {
		PROCESSING, COMPLETED
	}

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Enumerated(EnumType.STRING)
	@Column(name = "client_service", nullable = false, length = 16)
	private ClientService clientService;

	@Column(nullable = false, length = 64)
	private String operation;

	@Column(name = "request_key", nullable = false, length = 100)
	private String requestKey;

	@Column(name = "request_fingerprint", nullable = false, length = 64, columnDefinition = "char(64)")
	private String requestFingerprint;

	@Column(name = "transaction_id")
	private Long transactionId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private Status status;

	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(name = "response_status")
	private Integer responseStatus;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "response_payload", columnDefinition = "json")
	private String responsePayload;

	@Column(name = "created_at", nullable = false)
	private LocalDateTime createdAt;

	@Column(name = "completed_at")
	private LocalDateTime completedAt;

	public IdempotencyRequest(ClientService clientService, String operation, String requestKey,
		String requestFingerprint, LocalDateTime createdAt) {
		this.clientService = Objects.requireNonNull(clientService, "요청 서비스가 필요합니다.");

		this.operation = requireAscii(operation, 64, "작업 구분");
		this.requestKey = requireAscii(requestKey, 100, "요청 키");

		if (requestFingerprint == null || !requestFingerprint.matches("[0-9a-f]{64}")) {
			throw new IllegalArgumentException("요청 지문은 소문자 16진수 64자리여야 합니다.");
		}

		this.requestFingerprint = requestFingerprint;
		this.createdAt = Objects.requireNonNull(createdAt, "요청 시각이 필요합니다.");
		this.status = Status.PROCESSING;
	}

	public boolean matchesFingerprint(String fingerprint) {
		return requestFingerprint.equals(fingerprint);
	}

	public boolean isCompleted() {
		return status == Status.COMPLETED;
	}

	public void complete(int responseStatus, String responsePayload, LocalDateTime completedAt) {
		if (status != Status.PROCESSING) {
			throw new IllegalStateException("이미 완료된 요청입니다.");
		}

		if (responseStatus < 200 || responseStatus > 599) {
			throw new IllegalArgumentException("응답 상태 코드는 200~599여야 합니다.");
		}

		if (responsePayload == null || responsePayload.isBlank()) {
			throw new IllegalArgumentException("응답 JSON이 필요합니다.");
		}

		Objects.requireNonNull(completedAt, "완료 시각이 필요합니다.");

		if (completedAt.isBefore(createdAt)) {
			throw new IllegalArgumentException("완료 시각은 요청 시각보다 빠를 수 없습니다.");
		}

		this.responseStatus = responseStatus;
		this.responsePayload = responsePayload;
		this.completedAt = completedAt;
		this.status = Status.COMPLETED;
	}

	private static String requireAscii(String value, int maxLength, String fieldName) {
		if (value == null || !value.matches("[\\x21-\\x7E]{1," + maxLength + "}")) {
			throw new IllegalArgumentException(fieldName + "은 공백 없는 ASCII 문자 1~" + maxLength + "자여야 합니다.");
		}

		return value;
	}
}