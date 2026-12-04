package com.wonday.wonbankapi.notification.entity;

import static org.assertj.core.api.Assertions.*;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import com.wonday.wonbankapi.account.entity.BankAccount;
import com.wonday.wonbankapi.outbox.entity.OutboxEvent;
import com.wonday.wonbankapi.support.TestFixtures;
import com.wonday.wonbankapi.transaction.entity.BankEntry;
import com.wonday.wonbankapi.transaction.entity.BankTransaction;

@DisplayName("내부 입출금 알림 엔티티 단위 테스트")
class BankNotificationTest {

	private static final Long CUSTOMER_ID = 20L;
	private static final Long ACCOUNT_ID = 200L;
	private static final Long TRANSACTION_ID = 300L;
	private static final Long EVENT_ID = 400L;
	private static final Long ENTRY_ID = 500L;

	private static final String TRANSFER_REF = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee";

	private static final String EVENT_REF = "bbbbbbbb-cccc-4ddd-8eee-ffffffffffff";

	private LocalDateTime now;
	private BankAccount account;
	private BankTransaction transaction;
	private OutboxEvent event;
	private BankEntry entry;

	@BeforeEach
	void setUp() {
		now = TestFixtures.nowUtc();

		account = TestFixtures.account(CUSTOMER_ID);
		ReflectionTestUtils.setField(account, "id", ACCOUNT_ID);

		transaction = BankTransaction.requestTransfer(TRANSFER_REF, 100L, ACCOUNT_ID, 1_000L, "테스트 송금인", now);

		ReflectionTestUtils.setField(transaction, "id", TRANSACTION_ID);
		transaction.succeed(now);

		// 이 테스트에서는 payload 직렬화 대신 참조 관계와 시간을 검증한다.
		event = OutboxEvent.pending(transaction, EVENT_REF, "{}");
		ReflectionTestUtils.setField(event, "id", EVENT_ID);

		entry = BankEntry.credit(transaction, now);
		ReflectionTestUtils.setField(entry, "id", ENTRY_ID);
	}

	@Test
	@DisplayName("이벤트·원장·계좌가 일치하면 소유자에게 미읽음 알림을 생성한다")
	void createsUnreadNotification() {
		BankNotification notification = create(now);

		assertThat(notification.getId()).isNull();
		assertThat(notification.getCustomerId()).isEqualTo(CUSTOMER_ID);
		assertThat(notification.getAccountId()).isEqualTo(ACCOUNT_ID);
		assertThat(notification.getTransactionId()).isEqualTo(TRANSACTION_ID);
		assertThat(notification.getEntryId()).isEqualTo(ENTRY_ID);
		assertThat(notification.getOutboxEventId()).isEqualTo(EVENT_ID);
		assertThat(notification.getCreatedAt()).isEqualTo(now);
		assertThat(notification.getReadAt()).isNull();

		String reference = notification.getNotificationRef();

		assertThat(reference).isNotBlank();
		assertThat(UUID.fromString(reference).toString()).isEqualTo(reference);
	}

	@Test
	@DisplayName("출금 원장도 출금 계좌 소유자의 알림으로 생성한다")
	void createsNotificationForDebitEntry() {
		BankAccount source = TestFixtures.account(10L);
		ReflectionTestUtils.setField(source, "id", 100L);

		BankEntry debit = BankEntry.debit(transaction, now);
		ReflectionTestUtils.setField(debit, "id", 501L);

		BankNotification notification = BankNotification.create(event, debit, source, now);

		assertThat(notification.getCustomerId()).isEqualTo(10L);
		assertThat(notification.getAccountId()).isEqualTo(100L);
		assertThat(notification.getEntryId()).isEqualTo(501L);
		assertThat(notification.getTransactionId()).isEqualTo(TRANSACTION_ID);
		assertThat(notification.getOutboxEventId()).isEqualTo(EVENT_ID);
	}

	@Test
	@DisplayName("알림 생성 시각은 DB 정밀도에 맞게 마이크로초로 절삭한다")
	void truncatesCreationTimeToMicroseconds() {
		LocalDateTime input = now.plusSeconds(1).withNano(123456789);

		BankNotification notification = create(input);

		assertThat(notification.getCreatedAt()).isEqualTo(input.truncatedTo(ChronoUnit.MICROS));
		assertThat(notification.getCreatedAt().getNano()).isEqualTo(123456000);
	}

	@ParameterizedTest
	@ValueSource(strings = {"event", "entry", "account"})
	@DisplayName("이벤트·원장·계좌 중 하나라도 없으면 알림을 생성하지 않는다")
	void rejectsMissingSource(String missing) {
		assertThatThrownBy(() -> BankNotification.create(missing.equals("event") ? null : event,
			missing.equals("entry") ? null : entry, missing.equals("account") ? null : account, now)).isInstanceOf(
			NullPointerException.class);
	}

	@ParameterizedTest
	@ValueSource(strings = {"event", "entry", "account", "customer", "transaction"})
	@DisplayName("저장된 ID가 없는 참조 정보로는 알림을 생성하지 않는다")
	void rejectsUnsavedReference(String missing) {
		switch (missing) {
			case "event" -> ReflectionTestUtils.setField(event, "id", null);
			case "entry" -> ReflectionTestUtils.setField(entry, "id", null);
			case "account" -> ReflectionTestUtils.setField(account, "id", null);
			case "customer" -> ReflectionTestUtils.setField(account, "customerId", null);
			case "transaction" -> ReflectionTestUtils.setField(event, "transactionId", null);
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		assertThatThrownBy(() -> create(now)).isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@ValueSource(longs = {0L, -1L})
	@DisplayName("원장 ID가 0 이하이면 알림 생성을 거절한다")
	void rejectsNonPositiveEntryId(long invalidId) {
		ReflectionTestUtils.setField(entry, "id", invalidId);

		assertThatThrownBy(() -> create(now)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("거래 완료 유형이 아닌 이벤트는 알림 생성에 사용할 수 없다")
	void rejectsUnsupportedEventType() {
		ReflectionTestUtils.setField(event, "eventType", "UNSUPPORTED_EVENT");

		assertThatThrownBy(() -> create(now)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("거래 완료");
	}

	@Test
	@DisplayName("이벤트와 원장의 거래가 다르면 알림 생성을 거절한다")
	void rejectsMismatchedTransaction() {
		ReflectionTestUtils.setField(entry, "transactionId", 999L);

		assertThatThrownBy(() -> create(now)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("거래가 일치");
	}

	@Test
	@DisplayName("원장과 대상 계좌가 다르면 알림 생성을 거절한다")
	void rejectsMismatchedAccount() {
		ReflectionTestUtils.setField(entry, "accountId", 999L);

		assertThatThrownBy(() -> create(now)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("계좌가 일치");
	}

	@ParameterizedTest
	@ValueSource(strings = {"event", "entry"})
	@DisplayName("이벤트 발생 또는 원장 기록보다 이른 시각에 알림을 생성할 수 없다")
	void rejectsCreationBeforeSourceTime(String laterSource) {
		if (laterSource.equals("event")) {
			ReflectionTestUtils.setField(event, "occurredAt", now.plusSeconds(1));
		} else {
			ReflectionTestUtils.setField(entry, "recordedAt", now.plusSeconds(1));
		}

		assertThatThrownBy(() -> create(now)).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("빠를 수 없습니다");
	}

	@Test
	@DisplayName("생성 시각이 없으면 알림을 생성할 수 없다")
	void rejectsMissingCreationTime() {
		assertThatThrownBy(() -> BankNotification.create(event, entry, account, null)).isInstanceOf(
			NullPointerException.class);
	}

	@Test
	@DisplayName("읽음 처리 시 시각을 마이크로초로 절삭하여 저장한다")
	void marksNotificationRead() {
		BankNotification notification = create(now);
		LocalDateTime readAt = now.plusSeconds(10).withNano(987654321);

		notification.markRead(readAt);

		assertThat(notification.getReadAt()).isEqualTo(readAt.truncatedTo(ChronoUnit.MICROS));
	}

	@Test
	@DisplayName("알림 생성과 같은 시각에도 읽음 처리할 수 있다")
	void allowsReadAtCreationTime() {
		BankNotification notification = create(now);

		notification.markRead(now);

		assertThat(notification.getReadAt()).isEqualTo(now);
	}

	@Test
	@DisplayName("읽음 처리를 반복해도 최초 읽음 시각을 유지한다")
	void preservesFirstReadTime() {
		BankNotification notification = create(now);
		LocalDateTime firstReadAt = now.plusSeconds(10);

		notification.markRead(firstReadAt);
		notification.markRead(now.plusSeconds(20));

		assertThat(notification.getReadAt()).isEqualTo(firstReadAt);
	}

	@Test
	@DisplayName("생성 이전 시각의 읽음 처리는 거절하고 미읽음 상태를 유지한다")
	void rejectsReadBeforeCreation() {
		BankNotification notification = create(now);

		assertThatThrownBy(() -> notification.markRead(now.minusNanos(1_000))).isInstanceOf(
			IllegalArgumentException.class).hasMessageContaining("생성 시각보다 빠를 수 없습니다");

		assertThat(notification.getReadAt()).isNull();
	}

	@Test
	@DisplayName("최초 읽음 시각이 없으면 거절하고 미읽음 상태를 유지한다")
	void rejectsMissingReadTime() {
		BankNotification notification = create(now);

		assertThatThrownBy(() -> notification.markRead(null)).isInstanceOf(NullPointerException.class);

		assertThat(notification.getReadAt()).isNull();
	}

	private BankNotification create(LocalDateTime createdAt) {
		return BankNotification.create(event, entry, account, createdAt);
	}
}