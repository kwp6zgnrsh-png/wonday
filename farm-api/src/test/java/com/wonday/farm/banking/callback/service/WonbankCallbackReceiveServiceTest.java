package com.wonday.farm.banking.callback.service;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.OffsetDateTime;
import java.util.Locale;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.wonday.farm.banking.callback.dto.WonbankTransactionSucceededEvent;
import com.wonday.farm.banking.callback.serialization.WonbankCallbackJson;

import tools.jackson.databind.ObjectMapper;

/* kwp6zgnrsh */
@DisplayName("원뱅킹 콜백 수신 서비스 단위 테스트")
class WonbankCallbackReceiveServiceTest {

	private static final String EVENT_REF = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

	private static final String OTHER_EVENT_REF = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

	private final WonbankCallbackJson json = new WonbankCallbackJson(new ObjectMapper());

	private final WonbankCallbackInboxStore store = mock(WonbankCallbackInboxStore.class);

	private final WonbankCallbackReceiveService service = new WonbankCallbackReceiveService(json, store);

	private WonbankTransactionSucceededEvent event;
	private String payload;

	@BeforeEach
	void setUp() {
		OffsetDateTime time = OffsetDateTime.parse("2026-12-07T12:00:00+09:00");

		event = new WonbankTransactionSucceededEvent(1, EVENT_REF, "TRANSACTION_SUCCEEDED", time, "FARM",
			"cccccccc-cccc-4ccc-8ccc-cccccccccccc", "SALARY", "salary:31", "dddddddd-dddd-4ddd-8ddd-dddddddddddd",
			"eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee", 120_000L, "KRW", "SUCCEEDED", time);

		payload = json.encode(event);
	}

	@Test
	@DisplayName("헤더와 본문의 이벤트 ID가 일치하면 저장 서비스를 호출한다")
	void receivesEvent() {
		service.receive(EVENT_REF, payload);

		verify(store).receive(event);
		verify(store, never()).confirmExisting(event);
	}

	@Test
	@DisplayName("이벤트 헤더 UUID의 대소문자 차이를 정규화한다")
	void normalizesHeaderUuid() {
		service.receive(EVENT_REF.toUpperCase(Locale.ROOT), payload);

		verify(store).receive(event);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"", "invalid", "1-1-1-1-1", " aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
		"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa "})
	@DisplayName("잘못된 이벤트 헤더는 저장 전에 400으로 거절한다")
	void rejectsInvalidHeader(String header) {
		assertBadRequest(() -> service.receive(header, payload));

		verifyNoInteractions(store);
	}

	@Test
	@DisplayName("헤더와 본문의 이벤트 ID가 다르면 저장하지 않는다")
	void rejectsDifferentEventId() {
		assertBadRequest(() -> service.receive(OTHER_EVENT_REF, payload));

		verifyNoInteractions(store);
	}

	@Test
	@DisplayName("잘못된 JSON 본문은 저장하지 않는다")
	void rejectsInvalidPayload() {
		assertBadRequest(() -> service.receive(EVENT_REF, "{"));

		verifyNoInteractions(store);
	}

	@Test
	@DisplayName("삽입 충돌 후 동일 이벤트가 확인되면 정상 중복으로 처리한다")
	void confirmsExistingEventAfterInsertConflict() {
		DataIntegrityViolationException conflict = new DataIntegrityViolationException("동시 삽입 충돌");

		doThrow(conflict).when(store).receive(event);
		when(store.confirmExisting(event)).thenReturn(true);

		service.receive(EVENT_REF, payload);

		InOrder order = inOrder(store);

		order.verify(store).receive(event);
		order.verify(store).confirmExisting(event);
	}

	@Test
	@DisplayName("삽입이 실패했어도 기존 이벤트가 없으면 원래 오류를 전달한다")
	void propagatesInsertFailureWhenNoExistingEvent() {
		DataIntegrityViolationException failure = new DataIntegrityViolationException("저장 제약 위반");

		doThrow(failure).when(store).receive(event);
		when(store.confirmExisting(event)).thenReturn(false);

		assertThatThrownBy(() -> service.receive(EVENT_REF, payload)).isSameAs(failure);
	}

	@Test
	@DisplayName("삽입 충돌 후 기존 내용이 다르면 409를 전달한다")
	void propagatesContentConflict() {
		doThrow(new DataIntegrityViolationException("동시 삽입 충돌")).when(store).receive(event);

		when(store.confirmExisting(event)).thenThrow(
			new ResponseStatusException(HttpStatus.CONFLICT, "같은 이벤트 ID의 내용이 다릅니다."));

		assertThatThrownBy(() -> service.receive(EVENT_REF, payload)).isInstanceOfSatisfying(
			ResponseStatusException.class, exception -> assertThat(exception.getStatusCode().value()).isEqualTo(409));
	}

	@Test
	@DisplayName("일반 저장 오류는 중복 요청으로 바꾸지 않는다")
	void doesNotTreatOtherFailureAsDuplicate() {
		IllegalStateException failure = new IllegalStateException("저장 처리 실패");

		doThrow(failure).when(store).receive(event);

		assertThatThrownBy(() -> service.receive(EVENT_REF, payload)).isSameAs(failure);

		verify(store, never()).confirmExisting(event);
	}

	private static void assertBadRequest(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(400));
	}
}