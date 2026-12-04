package com.wonday.wonbankapi.notification.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.customer.entity.BankCustomer;
import com.wonday.wonbankapi.customer.entity.BankCustomer.CustomerStatus;
import com.wonday.wonbankapi.customer.repository.BankCustomerRepository;
import com.wonday.wonbankapi.notification.dto.BankNotificationPageResponse;
import com.wonday.wonbankapi.notification.dto.BankNotificationReadResponse;
import com.wonday.wonbankapi.notification.dto.BankNotificationResponse;
import com.wonday.wonbankapi.notification.dto.BankNotificationUnreadCountResponse;
import com.wonday.wonbankapi.notification.entity.BankNotification;
import com.wonday.wonbankapi.notification.repository.BankNotificationRepository;
import com.wonday.wonbankapi.notification.repository.BankNotificationRepository.NotificationRow;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class BankNotificationService {

	private final BankCustomerRepository customers;
	private final BankNotificationRepository notifications;
	private final Clock clock;

	public BankNotificationPageResponse findMyNotifications(@Nullable Long customerId, @Nullable Long cursor, int size,
		boolean unreadOnly) {
		BankCustomer customer = requireActiveCustomer(customerId);

		if (size < 1 || size > 100) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "조회 개수는 1~100이어야 합니다.");
		}

		if (cursor != null && cursor <= 0) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "조회 커서는 양수여야 합니다.");
		}

		// 한 건 더 읽어서 다음 페이지 존재 여부를 판단한다.
		List<NotificationRow> rows = notifications.findInbox(customer.getId(), cursor, unreadOnly,
			PageRequest.of(0, size + 1));

		boolean hasNext = rows.size() > size;

		List<NotificationRow> visibleRows = hasNext ? rows.subList(0, size) : rows;

		List<BankNotificationResponse> items = visibleRows.stream().map(BankNotificationResponse::from).toList();

		Long nextCursor = hasNext ? visibleRows.getLast().getId() : null;

		return new BankNotificationPageResponse(items, nextCursor, hasNext);
	}

	public BankNotificationUnreadCountResponse countMyUnread(@Nullable Long customerId) {
		BankCustomer customer = requireActiveCustomer(customerId);

		long count = notifications.countByCustomerIdAndReadAtIsNull(customer.getId());

		return new BankNotificationUnreadCountResponse(count);
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public BankNotificationReadResponse markMyNotificationRead(@Nullable Long customerId, String notificationRef) {
		BankCustomer customer = requireActiveCustomer(customerId);
		String canonicalRef = canonicalReference(notificationRef);

		// 소유자 조건과 행 잠금을 함께 적용한다.
		BankNotification notification = notifications.findByNotificationRefAndCustomerId(canonicalRef, customer.getId())
			.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "알림을 찾을 수 없습니다."));

		LocalDateTime readAt = nowUtc();

		// 시계 차이로 생성 시각보다 이른 읽음 시각이 저장되지 않게 한다.
		if (readAt.isBefore(notification.getCreatedAt())) {
			readAt = notification.getCreatedAt();
		}

		notification.markRead(readAt);
		notifications.saveAndFlush(notification);

		LocalDateTime savedReadAt = Objects.requireNonNull(notification.getReadAt(), "읽음 처리된 알림의 읽음 시각이 필요합니다.");

		return new BankNotificationReadResponse(notification.getNotificationRef(),
			savedReadAt.atOffset(ZoneOffset.UTC).withOffsetSameInstant(ZoneOffset.ofHours(9)));
	}

	private BankCustomer requireActiveCustomer(@Nullable Long customerId) {
		if (customerId == null || customerId <= 0) {
			throw unauthorized();
		}

		BankCustomer customer = customers.findById(customerId).orElseThrow(this::unauthorized);

		if (customer.getStatus() != CustomerStatus.ACTIVE) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이용할 수 없는 고객 상태입니다.");
		}

		return customer;
	}

	private String canonicalReference(String value) {
		if (value == null) {
			throw invalidReference();
		}

		try {
			String canonical = UUID.fromString(value).toString();

			if (!canonical.equalsIgnoreCase(value)) {
				throw invalidReference();
			}

			return canonical;
		} catch (IllegalArgumentException exception) {
			throw invalidReference();
		}
	}

	private ResponseStatusException unauthorized() {
		return new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요.");
	}

	private ResponseStatusException invalidReference() {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, "알림 참조값은 UUID 형식이어야 합니다.");
	}

	private LocalDateTime nowUtc() {
		return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
	}
}