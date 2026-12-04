package com.wonday.wonbankapi.notification.sse;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpSession;

import jakarta.servlet.http.HttpSessionEvent;

@ExtendWith(MockitoExtension.class)
@DisplayName("은행 알림 세션 종료 리스너 단위 테스트")
class BankNotificationSessionListenerTest {

	@Mock
	private BankNotificationSseRegistry registry;

	private BankNotificationSessionListener listener;

	@BeforeEach
	void setUp() {
		listener = new BankNotificationSessionListener(registry);
	}

	@Test
	@DisplayName("세션 종료 이벤트가 발생하면 해당 세션의 SSE 연결을 닫는다")
	void closesConnectionsWhenSessionIsDestroyed() {
		MockHttpSession session = new MockHttpSession();
		String sessionId = session.getId();

		HttpSessionEvent event = new HttpSessionEvent(session);

		session.invalidate();
		listener.sessionDestroyed(event);

		verify(registry).closeSession(sessionId);
		verifyNoMoreInteractions(registry);
	}

	@Test
	@DisplayName("세션 ID 변경 시 새 ID가 아닌 이전 ID의 연결을 닫는다")
	void closesOldSessionConnectionsAfterIdChange() {
		MockHttpSession session = new MockHttpSession();
		String oldSessionId = session.getId();

		session.changeSessionId();

		String newSessionId = session.getId();

		assertThat(newSessionId).isNotEqualTo(oldSessionId);

		listener.sessionIdChanged(new HttpSessionEvent(session), oldSessionId);

		verify(registry).closeSession(oldSessionId);
		verify(registry, never()).closeSession(newSessionId);
		verifyNoMoreInteractions(registry);
	}

	@Test
	@DisplayName("새 세션 생성만으로 기존 SSE 연결을 닫지 않는다")
	void doesNotCloseConnectionsWhenSessionIsCreated() {
		MockHttpSession session = new MockHttpSession();

		listener.sessionCreated(new HttpSessionEvent(session));

		verifyNoInteractions(registry);
	}
}