package com.wonday.wonbankapi.notification.api;

import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.notification.dto.BankNotificationPageResponse;
import com.wonday.wonbankapi.notification.dto.BankNotificationReadResponse;
import com.wonday.wonbankapi.notification.dto.BankNotificationUnreadCountResponse;
import com.wonday.wonbankapi.notification.service.BankNotificationService;

import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/notifications")
public class BankNotificationApi {

	private final BankNotificationService service;

	@GetMapping
	public ResponseEntity<BankNotificationPageResponse> findMyNotifications(
		@AuthenticationPrincipal @Nullable CustomerPrincipal principal,
		@RequestParam(name = "cursor", required = false) @Nullable String cursor,
		@RequestParam(name = "size", defaultValue = "20") String size,
		@RequestParam(name = "unreadOnly", defaultValue = "false") String unreadOnly) {
		Long parsedCursor = cursor == null ? null : parsePositiveDecimal(cursor, "조회 커서");

		long parsedSize = parsePositiveDecimal(size, "조회 개수");

		if (parsedSize > 100) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "조회 개수는 1~100이어야 합니다.");
		}

		BankNotificationPageResponse response = service.findMyNotifications(
			principal == null ? null : principal.getCustomerId(), parsedCursor, (int)parsedSize,
			parseUnreadOnly(unreadOnly));

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}

	@GetMapping("/unread-count")
	public ResponseEntity<BankNotificationUnreadCountResponse> countMyUnread(
		@AuthenticationPrincipal @Nullable CustomerPrincipal principal) {
		BankNotificationUnreadCountResponse response = service.countMyUnread(
			principal == null ? null : principal.getCustomerId());

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}

	@PostMapping("/{notificationRef}/read")
	public ResponseEntity<BankNotificationReadResponse> markMyNotificationRead(
		@AuthenticationPrincipal @Nullable CustomerPrincipal principal,
		@PathVariable("notificationRef") String notificationRef) {
		BankNotificationReadResponse response = service.markMyNotificationRead(
			principal == null ? null : principal.getCustomerId(), notificationRef);

		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
	}

	private long parsePositiveDecimal(String value, String field) {
		if (!value.matches("[0-9]{1,19}")) {
			throw invalidNumber(field);
		}

		try {
			long parsed = Long.parseLong(value);

			if (parsed <= 0) {
				throw invalidNumber(field);
			}

			return parsed;
		} catch (NumberFormatException exception) {
			throw invalidNumber(field);
		}
	}

	private boolean parseUnreadOnly(String value) {
		return switch (value) {
			case "true" -> true;
			case "false" -> false;
			default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "unreadOnly는 true 또는 false여야 합니다.");
		};
	}

	private ResponseStatusException invalidNumber(String field) {
		return new ResponseStatusException(HttpStatus.BAD_REQUEST, field + "는 양의 10진수 정수여야 합니다.");
	}
}