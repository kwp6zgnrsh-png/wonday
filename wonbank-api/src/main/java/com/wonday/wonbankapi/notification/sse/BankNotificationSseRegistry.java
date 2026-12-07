package com.wonday.wonbankapi.notification.sse;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.notification.dto.BankNotificationSignal;

import jakarta.servlet.http.HttpSession;

@Component
public class BankNotificationSseRegistry {

	private static final long CONNECTION_TIMEOUT_MILLIS = 60_000L;
	private static final int MAX_CONNECTIONS_PER_CUSTOMER = 5;
	private static final int MAX_TOTAL_CONNECTIONS = 1_000;

	private final ConcurrentMap<Long, ConcurrentMap<String, Connection>> connections = new ConcurrentHashMap<>();

	private final Semaphore capacity = new Semaphore(MAX_TOTAL_CONNECTIONS);

	private final SessionRepository<?> sessionRepository;

	// Servlet 세션을 사용하는 기존 단위 테스트/호출자와의 호환 경로다.
	public BankNotificationSseRegistry() {
		this((SessionRepository<?>)null);
	}

	@Autowired
	public BankNotificationSseRegistry(ObjectProvider<SessionRepository<?>> repositories) {
		this(repositories.getIfAvailable());
	}

	BankNotificationSseRegistry(SessionRepository<?> sessionRepository) {
		this.sessionRepository = sessionRepository;
	}

	public SseEmitter open(Long customerId, HttpSession session) {
		if (customerId == null || customerId <= 0 || session == null || !isAuthenticatedSession(session, customerId)) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요.");
		}

		if (!capacity.tryAcquire()) {
			throw tooManyConnections();
		}

		SseEmitter emitter = new SseEmitter(CONNECTION_TIMEOUT_MILLIS);

		Connection connection = new Connection(UUID.randomUUID().toString(), customerId, session.getId(), session,
			emitter);

		emitter.onCompletion(() -> remove(connection));
		emitter.onTimeout(() -> close(connection));
		emitter.onError(exception -> remove(connection));

		try {
			connections.compute(customerId, (id, current) -> {
				ConcurrentMap<String, Connection> customerConnections =
					current == null ? new ConcurrentHashMap<>() : current;

				if (customerConnections.size() >= MAX_CONNECTIONS_PER_CUSTOMER) {
					throw tooManyConnections();
				}

				customerConnections.put(connection.id, connection);
				return customerConnections;
			});
		} catch (RuntimeException exception) {
			capacity.release();
			throw exception;
		}

		// 재연결 시에도 현재 알림 목록을 다시 확인할 수 있도록 신호를 보낸다.
		send(connection, SseEmitter.event().name("ready").reconnectTime(3_000L).data(Map.of("connected", true)));

		return emitter;
	}

	public void sendNotification(Long customerId, BankNotificationSignal signal) {
		ConcurrentMap<String, Connection> customerConnections = connections.get(customerId);

		if (customerConnections == null) {
			// 접속하지 않은 고객의 알림은 DB에 보관된 상태로 유지한다.
			return;
		}

		for (Connection connection : customerConnections.values()) {
			send(connection, SseEmitter.event().id(signal.notificationRef()).name("notification").data(signal));
		}
	}

	public void heartbeat() {
		for (ConcurrentMap<String, Connection> customerConnections : connections.values()) {

			for (Connection connection : customerConnections.values()) {
				send(connection, SseEmitter.event().comment("heartbeat"));
			}
		}
	}

	public void closeSession(String sessionId) {
		for (ConcurrentMap<String, Connection> customerConnections : connections.values()) {

			for (Connection connection : customerConnections.values()) {
				if (connection.sessionId.equals(sessionId)) {
					close(connection);
				}
			}
		}
	}

	public void closeCustomer(Long customerId) {
		ConcurrentMap<String, Connection> customerConnections = connections.get(customerId);

		if (customerConnections == null) {
			return;
		}

		for (Connection connection : customerConnections.values()) {
			close(connection);
		}
	}

	public Set<Long> connectedCustomerIds() {
		return Set.copyOf(connections.keySet());
	}

	private void send(Connection connection, SseEmitter.SseEventBuilder event) {
		// 같은 연결의 여러 전송이 서로 섞이지 않도록 한다.
		synchronized (connection) {
			if (connection.removed.get()) {
				return;
			}

			if (!isAuthenticatedSession(connection.session, connection.customerId)) {
				close(connection);
				return;
			}

			try {
				connection.emitter.send(event);
			} catch (IOException | IllegalStateException exception) {
				// SSE 실패는 이미 저장된 알림이나 금융거래를 실패시키지 않는다.
				close(connection);
			}
		}
	}

	private boolean isAuthenticatedSession(HttpSession session, Long customerId) {
		try {
			Object stored;

			if (sessionRepository == null) {
				stored = session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
			} else {
				// SSE가 잡고 있는 HttpSession 객체는 다른 인스턴스의 로그아웃/만료를 반영하지 않는다.
				// ready/heartbeat/알림을 보낼 때마다 공유 저장소의 현재 인증을 확인한다.
				Session current = sessionRepository.findById(session.getId());
				if (current == null) {
					return false;
				}
				stored = current.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
			}

			if (!(stored instanceof SecurityContext context)) {
				return false;
			}

			Authentication authentication = context.getAuthentication();

			if (authentication == null || !authentication.isAuthenticated()) {
				return false;
			}

			if (!(authentication.getPrincipal() instanceof CustomerPrincipal principal)) {
				return false;
			}

			return customerId.equals(principal.getCustomerId()) && authentication.getAuthorities()
				.stream()
				.anyMatch(authority -> "ROLE_CUSTOMER".equals(authority.getAuthority()));
		} catch (IllegalStateException | DataAccessException exception) {
			// 로그아웃·만료 또는 Redis 장애 때 알림을 보내지 않는다.
			return false;
		}
	}

	private void close(Connection connection) {
		remove(connection);
		connection.emitter.complete();
	}

	private void remove(Connection connection) {
		// 완료·타임아웃·오류 콜백이 겹쳐도 한 번만 정리한다.
		if (!connection.removed.compareAndSet(false, true)) {
			return;
		}

		connections.computeIfPresent(connection.customerId, (customerId, customerConnections) -> {
			customerConnections.remove(connection.id, connection);

			return customerConnections.isEmpty() ? null : customerConnections;
		});

		capacity.release();
	}

	private ResponseStatusException tooManyConnections() {
		return new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "알림 연결 수를 초과했습니다. 잠시 후 다시 시도해 주세요.");
	}

	private static final class Connection {

		private final String id;
		private final Long customerId;
		private final String sessionId;
		private final HttpSession session;
		private final SseEmitter emitter;
		private final AtomicBoolean removed = new AtomicBoolean();

		private Connection(String id, Long customerId, String sessionId, HttpSession session, SseEmitter emitter) {
			this.id = id;
			this.customerId = customerId;
			this.sessionId = sessionId;
			this.session = session;
			this.emitter = emitter;
		}
	}
}