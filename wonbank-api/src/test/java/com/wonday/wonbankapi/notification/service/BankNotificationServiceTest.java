package com.wonday.wonbankapi.notification.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.wonbankapi.account.entity.BankAccount;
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
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;
import com.wonday.wonbankapi.transaction.entity.BankTransaction.TransactionType;

@ExtendWith(MockitoExtension.class)
@DisplayName("본인 알림 조회 및 읽음 처리 서비스 단위 테스트")
class BankNotificationServiceTest {

	private static final Long CUSTOMER_ID = 20L;

	private static final String NOTIFICATION_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String SECOND_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private static final String ACCOUNT_REF = "cccccccc-dddd-4eee-8fff-aaaaaaaaaaaa";

	private static final String TRANSACTION_REF = "dddddddd-eeee-4fff-8aaa-bbbbbbbbbbbb";

	@Mock
	private BankCustomerRepository customers;

	@Mock
	private BankNotificationRepository notifications;

	private BankNotificationService service;
	private BankCustomer customer;
	private LocalDateTime now;

	@BeforeEach
	void setUp() {
		service = new BankNotificationService(customers, notifications, TestFixtures.CLOCK);

		customer = TestFixtures.customer(CUSTOMER_ID);
		now = TestFixtures.nowUtc();
	}

	@Test
	@DisplayName("조회 개수보다 한 건 더 읽고 마지막 반환 행의 ID를 다음 커서로 사용한다")
	void returnsNextCursorFromLastVisibleRow() {
		stubCustomer();

		NotificationRow first = row(NOTIFICATION_REF);
		NotificationRow second = row(SECOND_REF);

		// 다음 페이지 존재 여부만 확인하므로 추가 행의 상세 정보는 읽지 않는다.
		NotificationRow extra = mock(NotificationRow.class);

		when(second.getId()).thenReturn(20L);

		when(notifications.findInbox(CUSTOMER_ID, null, false, PageRequest.of(0, 3))).thenReturn(
			List.of(first, second, extra));

		BankNotificationPageResponse response = service.findMyNotifications(CUSTOMER_ID, null, 2, false);

		assertThat(response.notifications()).extracting(BankNotificationResponse::notificationRef)
			.containsExactly(NOTIFICATION_REF, SECOND_REF);

		assertThat(response.hasNext()).isTrue();
		assertThat(response.nextCursor()).isEqualTo(20L);

		verifyNoInteractions(extra);
	}

	@Test
	@DisplayName("다음 페이지가 없으면 커서는 null이고 hasNext는 false이다")
	void returnsLastPageWithoutNextCursor() {
		stubCustomer();

		NotificationRow row = row(NOTIFICATION_REF);

		when(notifications.findInbox(CUSTOMER_ID, 40L, false, PageRequest.of(0, 3))).thenReturn(List.of(row));

		BankNotificationPageResponse response = service.findMyNotifications(CUSTOMER_ID, 40L, 2, false);

		assertThat(response.notifications()).hasSize(1);
		assertThat(response.nextCursor()).isNull();
		assertThat(response.hasNext()).isFalse();
	}

	@Test
	@DisplayName("알림이 없으면 빈 목록과 다음 페이지 없음 정보를 반환한다")
	void returnsEmptyPage() {
		stubCustomer();

		when(notifications.findInbox(CUSTOMER_ID, null, false, PageRequest.of(0, 21))).thenReturn(List.of());

		BankNotificationPageResponse response = service.findMyNotifications(CUSTOMER_ID, null, 20, false);

		assertThat(response.notifications()).isEmpty();
		assertThat(response.nextCursor()).isNull();
		assertThat(response.hasNext()).isFalse();
	}

	@Test
	@DisplayName("미읽음 필터와 고객 ID 및 커서를 저장소에 전달한다")
	void passesUnreadFilterAndOwnerToRepository() {
		stubCustomer();

		when(notifications.findInbox(CUSTOMER_ID, 50L, true, PageRequest.of(0, 11))).thenReturn(List.of());

		service.findMyNotifications(CUSTOMER_ID, 50L, 10, true);

		verify(notifications).findInbox(CUSTOMER_ID, 50L, true, PageRequest.of(0, 11));
	}

	@Test
	@DisplayName("목록의 거래 정보와 모든 시각을 한국 시간대로 반환한다")
	void mapsNotificationAndTimesToKorea() {
		stubCustomer();

		NotificationRow row = row(NOTIFICATION_REF);
		LocalDateTime readAt = now.plusSeconds(5);

		when(row.getReadAt()).thenReturn(readAt);

		when(notifications.findInbox(CUSTOMER_ID, null, false, PageRequest.of(0, 21))).thenReturn(List.of(row));

		BankNotificationResponse response = service.findMyNotifications(CUSTOMER_ID, null, 20, false)
			.notifications()
			.getFirst();

		assertThat(response.notificationRef()).isEqualTo(NOTIFICATION_REF);
		assertThat(response.accountRef()).isEqualTo(ACCOUNT_REF);
		assertThat(response.transactionRef()).isEqualTo(TRANSACTION_REF);
		assertThat(response.transactionType()).isEqualTo(TransactionType.TRANSFER);
		assertThat(response.amountSigned()).isEqualTo(-1_000L);
		assertThat(response.currency()).isEqualTo("KRW");

		assertThat(response.recordedAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(response.createdAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(response.recordedAt().toInstant()).isEqualTo(now.toInstant(ZoneOffset.UTC));
		assertThat(response.createdAt().toInstant()).isEqualTo(now.toInstant(ZoneOffset.UTC));

		assertThat(response.readAt()).isNotNull();
		assertThat(response.readAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(response.readAt().toInstant()).isEqualTo(readAt.toInstant(ZoneOffset.UTC));
	}

	@Test
	@DisplayName("미읽음 알림의 응답에는 읽음 시각이 없다")
	void keepsUnreadTimeNull() {
		stubCustomer();

		NotificationRow row = row(NOTIFICATION_REF);

		when(notifications.findInbox(CUSTOMER_ID, null, false, PageRequest.of(0, 21))).thenReturn(List.of(row));

		BankNotificationResponse response = service.findMyNotifications(CUSTOMER_ID, null, 20, false)
			.notifications()
			.getFirst();

		assertThat(response.readAt()).isNull();
	}

	@ParameterizedTest
	@ValueSource(ints = {-1, 0, 101})
	@DisplayName("조회 개수가 1~100 범위를 벗어나면 저장소 조회 전에 400으로 거절한다")
	void rejectsInvalidSize(int size) {
		stubCustomer();

		assertHttpStatus(() -> service.findMyNotifications(CUSTOMER_ID, null, size, false), 400);

		verifyNoInteractions(notifications);
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L})
	@DisplayName("조회 커서가 0 이하이면 저장소 조회 전에 400으로 거절한다")
	void rejectsInvalidCursor(long cursor) {
		stubCustomer();

		assertHttpStatus(() -> service.findMyNotifications(CUSTOMER_ID, cursor, 20, false), 400);

		verifyNoInteractions(notifications);
	}

	@Test
	@DisplayName("본인 고객 ID로 조회한 미읽음 건수를 반환한다")
	void countsOwnUnreadNotifications() {
		stubCustomer();

		when(notifications.countByCustomerIdAndReadAtIsNull(CUSTOMER_ID)).thenReturn(7L);

		BankNotificationUnreadCountResponse response = service.countMyUnread(CUSTOMER_ID);

		assertThat(response.unreadCount()).isEqualTo(7L);

		verify(notifications).countByCustomerIdAndReadAtIsNull(CUSTOMER_ID);
	}

	@Test
	@DisplayName("고객 ID와 알림 참조값으로 잠금 조회한 뒤 읽음 처리한다")
	void marksOwnedNotificationRead() {
		stubCustomer();

		BankNotification notification = notification();

		when(notifications.findByNotificationRefAndCustomerId(NOTIFICATION_REF, CUSTOMER_ID)).thenReturn(
			Optional.of(notification));

		BankNotificationReadResponse response = service.markMyNotificationRead(CUSTOMER_ID, NOTIFICATION_REF);

		assertThat(notification.getReadAt()).isEqualTo(now);
		assertThat(response.notificationRef()).isEqualTo(NOTIFICATION_REF);
		assertThat(response.readAt().getOffset()).isEqualTo(ZoneOffset.ofHours(9));
		assertThat(response.readAt().toInstant()).isEqualTo(now.toInstant(ZoneOffset.UTC));

		InOrder order = inOrder(customers, notifications);

		order.verify(customers).findById(CUSTOMER_ID);
		order.verify(notifications).findByNotificationRefAndCustomerId(NOTIFICATION_REF, CUSTOMER_ID);
		order.verify(notifications).saveAndFlush(same(notification));
	}

	@Test
	@DisplayName("읽음 처리를 반복해도 최초 읽음 시각을 반환한다")
	void preservesFirstReadTime() {
		stubCustomer();

		BankNotification notification = notification();
		LocalDateTime firstReadAt = now.minusSeconds(10);

		notification.markRead(firstReadAt);

		when(notifications.findByNotificationRefAndCustomerId(NOTIFICATION_REF, CUSTOMER_ID)).thenReturn(
			Optional.of(notification));

		BankNotificationReadResponse response = service.markMyNotificationRead(CUSTOMER_ID, NOTIFICATION_REF);

		assertThat(notification.getReadAt()).isEqualTo(firstReadAt);
		assertThat(response.readAt().toInstant()).isEqualTo(firstReadAt.toInstant(ZoneOffset.UTC));
	}

	@Test
	@DisplayName("현재 시각보다 늦게 생성된 알림은 생성 시각으로 읽음 처리한다")
	void doesNotReadBeforeCreationTime() {
		stubCustomer();

		BankNotification notification = notification();
		LocalDateTime futureCreatedAt = now.plusSeconds(1);

		ReflectionTestUtils.setField(notification, "createdAt", futureCreatedAt);

		when(notifications.findByNotificationRefAndCustomerId(NOTIFICATION_REF, CUSTOMER_ID)).thenReturn(
			Optional.of(notification));

		BankNotificationReadResponse response = service.markMyNotificationRead(CUSTOMER_ID, NOTIFICATION_REF);

		assertThat(notification.getReadAt()).isEqualTo(futureCreatedAt);
		assertThat(response.readAt().toInstant()).isEqualTo(futureCreatedAt.toInstant(ZoneOffset.UTC));
	}

	@Test
	@DisplayName("대문자 UUID도 표준 소문자 참조값으로 소유자 조회한다")
	void normalizesUppercaseReference() {
		stubCustomer();

		BankNotification notification = notification();

		when(notifications.findByNotificationRefAndCustomerId(NOTIFICATION_REF, CUSTOMER_ID)).thenReturn(
			Optional.of(notification));

		service.markMyNotificationRead(CUSTOMER_ID, "AAAAAAAA-BBBB-4CCC-8DDD-EEEEEEEEEEEE");

		verify(notifications).findByNotificationRefAndCustomerId(NOTIFICATION_REF, CUSTOMER_ID);
	}

	@Test
	@DisplayName("소유자 조건에 맞는 알림이 없으면 404이며 저장하지 않는다")
	void rejectsMissingOrForeignNotification() {
		stubCustomer();

		when(notifications.findByNotificationRefAndCustomerId(NOTIFICATION_REF, CUSTOMER_ID)).thenReturn(
			Optional.empty());

		assertHttpStatus(() -> service.markMyNotificationRead(CUSTOMER_ID, NOTIFICATION_REF), 404);

		verify(notifications, never()).saveAndFlush(any(BankNotification.class));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", " ", "invalid", "1-1-1-1-1", " aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
		"aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee "})
	@DisplayName("표준 UUID 형식이 아닌 알림 참조값은 400으로 거절한다")
	void rejectsMalformedReference(String reference) {
		stubCustomer();

		assertHttpStatus(() -> service.markMyNotificationRead(CUSTOMER_ID, reference), 400);

		verifyNoInteractions(notifications);
	}

	@Test
	@DisplayName("읽음 저장 실패를 숨기지 않고 호출부로 전달한다")
	void propagatesReadSaveFailure() {
		stubCustomer();

		BankNotification notification = notification();
		IllegalStateException failure = new IllegalStateException("테스트 읽음 저장 실패");

		when(notifications.findByNotificationRefAndCustomerId(NOTIFICATION_REF, CUSTOMER_ID)).thenReturn(
			Optional.of(notification));

		when(notifications.saveAndFlush(same(notification))).thenThrow(failure);

		assertThatThrownBy(() -> service.markMyNotificationRead(CUSTOMER_ID, NOTIFICATION_REF)).isSameAs(failure);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0L, -1L})
	@DisplayName("고객 ID가 없거나 0 이하이면 모든 알림 기능을 401로 거절한다")
	void rejectsInvalidCustomerId(Long customerId) {
		assertAllOperationsRejected(customerId, 401);

		verifyNoInteractions(customers, notifications);
	}

	@Test
	@DisplayName("고객이 DB에 없으면 모든 알림 기능을 401로 거절한다")
	void rejectsMissingCustomer() {
		when(customers.findById(CUSTOMER_ID)).thenReturn(Optional.empty());

		assertAllOperationsRejected(CUSTOMER_ID, 401);

		verifyNoInteractions(notifications);
	}

	@ParameterizedTest
	@EnumSource(value = CustomerStatus.class, names = {"SUSPENDED", "CLOSED"})
	@DisplayName("정지·탈퇴 고객은 모든 알림 기능을 403으로 거절한다")
	void rejectsInactiveCustomer(CustomerStatus status) {
		ReflectionTestUtils.setField(customer, "status", status);
		stubCustomer();

		assertAllOperationsRejected(CUSTOMER_ID, 403);

		verifyNoInteractions(notifications);
	}

	private void stubCustomer() {
		when(customers.findById(CUSTOMER_ID)).thenReturn(Optional.of(customer));
	}

	private NotificationRow row(String reference) {
		NotificationRow row = mock(NotificationRow.class);

		when(row.getNotificationRef()).thenReturn(reference);
		when(row.getAccountRef()).thenReturn(ACCOUNT_REF);
		when(row.getTransactionRef()).thenReturn(TRANSACTION_REF);
		when(row.getTransactionType()).thenReturn(TransactionType.TRANSFER);
		when(row.getAmountSigned()).thenReturn(-1_000L);
		when(row.getCurrency()).thenReturn("KRW");
		when(row.getRecordedAt()).thenReturn(now);
		when(row.getCreatedAt()).thenReturn(now);

		return row;
	}

	private BankNotification notification() {
		LocalDateTime createdAt = now.minusMinutes(1);

		BankAccount account = TestFixtures.account(CUSTOMER_ID);
		ReflectionTestUtils.setField(account, "id", 200L);

		BankTransaction transaction = BankTransaction.requestTransfer(TRANSACTION_REF, 100L, 200L, 1_000L, "테스트 송금인",
			createdAt);

		ReflectionTestUtils.setField(transaction, "id", 300L);
		transaction.succeed(createdAt);

		OutboxEvent event = OutboxEvent.pending(transaction, SECOND_REF, "{}");

		ReflectionTestUtils.setField(event, "id", 400L);

		BankEntry entry = BankEntry.credit(transaction, createdAt);
		ReflectionTestUtils.setField(entry, "id", 500L);

		BankNotification notification = BankNotification.create(event, entry, account, createdAt);

		ReflectionTestUtils.setField(notification, "id", 600L);
		ReflectionTestUtils.setField(notification, "notificationRef", NOTIFICATION_REF);

		return notification;
	}

	private void assertAllOperationsRejected(Long customerId, int status) {
		assertHttpStatus(() -> service.findMyNotifications(customerId, null, 20, false), status);

		assertHttpStatus(() -> service.countMyUnread(customerId), status);

		assertHttpStatus(() -> service.markMyNotificationRead(customerId, NOTIFICATION_REF), status);
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}
}