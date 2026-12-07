package com.wonday.wonbankapi.notification.sse;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedConstruction;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.session.MapSession;
import org.springframework.session.SessionRepository;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter.DataWithMediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.wonday.wonbankapi.auth.security.CustomerPrincipal;
import com.wonday.wonbankapi.notification.dto.BankNotificationSignal;
import com.wonday.wonbankapi.support.TestFixtures;

@DisplayName("은행 알림 SSE 연결 관리 단위 테스트")
class BankNotificationSseRegistryTest {

	private static final String CONTEXT_KEY = HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

	private static final BankNotificationSignal SIGNAL = new BankNotificationSignal(
		"aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee");

	private final Map<SseEmitter, EmitterProbe> probes = new HashMap<>();

	private BankNotificationSseRegistry registry;
	private MockedConstruction<SseEmitter> emitterConstruction;

	@BeforeEach
	void setUp() {
		registry = new BankNotificationSseRegistry();

		emitterConstruction = mockConstruction(SseEmitter.class, (emitter, context) -> {
			EmitterProbe probe = new EmitterProbe();
			probe.timeoutMillis = (Long)context.arguments().getFirst();

			probes.put(emitter, probe);

			doAnswer(invocation -> {
				probe.completion = invocation.getArgument(0);
				return null;
			}).when(emitter).onCompletion(any(Runnable.class));

			doAnswer(invocation -> {
				probe.timeout = invocation.getArgument(0);
				return null;
			}).when(emitter).onTimeout(any(Runnable.class));

			doAnswer(invocation -> {
				probe.error = invocation.getArgument(0);
				return null;
			}).when(emitter).onError(any());

			doAnswer(invocation -> {
				SseEmitter.SseEventBuilder builder = invocation.getArgument(0);

				List<Object> parts = builder.build().stream().map(DataWithMediaType::getData).toList();

				probe.sent.add(new SentEvent(parts));
				return null;
			}).when(emitter).send(any(SseEmitter.SseEventBuilder.class));
		});
	}

	@AfterEach
	void tearDown() {
		emitterConstruction.close();
	}

	@Test
	@DisplayName("다른 인스턴스가 Redis 세션을 삭제하면 기존 SSE에 더 이상 알림을 보내지 않는다")
	void closesStreamAfterSharedSessionDeletion() {
		MockHttpSession session = authenticatedSession(1L);
		SessionRepository<MapSession> repository = sharedSessionRepository(session);
		registry = new BankNotificationSseRegistry(repository);
		SseEmitter emitter = registry.open(1L, session);

		when(repository.findById(session.getId())).thenReturn(null);
		registry.sendNotification(1L, SIGNAL);

		assertThat(probe(emitter).sent).hasSize(1);
		assertThat(registry.connectedCustomerIds()).isEmpty();
		verify(emitter).complete();
	}

	@Test
	@DisplayName("공유 저장소 인증이 제거되면 캐시된 HttpSession 인증을 재사용하지 않는다")
	void closesStreamWhenSharedAuthenticationIsRemoved() {
		MockHttpSession session = authenticatedSession(1L);
		SessionRepository<MapSession> repository = sharedSessionRepository(session);
		registry = new BankNotificationSseRegistry(repository);
		SseEmitter emitter = registry.open(1L, session);

		when(repository.findById(session.getId())).thenReturn(new MapSession(session.getId()));
		registry.heartbeat();

		assertThat(probe(emitter).sent).hasSize(1);
		verify(emitter).complete();
	}

	@Test
	@DisplayName("Redis 조회 장애 때 기존 SSE 인증을 신뢰하지 않고 연결을 정리한다")
	void closesStreamWhenSharedSessionStoreIsUnavailable() {
		MockHttpSession session = authenticatedSession(1L);
		SessionRepository<MapSession> repository = sharedSessionRepository(session);
		registry = new BankNotificationSseRegistry(repository);
		SseEmitter emitter = registry.open(1L, session);

		when(repository.findById(session.getId())).thenThrow(new DataAccessResourceFailureException("unavailable"));
		registry.heartbeat();

		assertThat(probe(emitter).sent).hasSize(1);
		verify(emitter).complete();
	}

	@SuppressWarnings("unchecked")
	private SessionRepository<MapSession> sharedSessionRepository(MockHttpSession session) {
		SessionRepository<MapSession> repository = mock(SessionRepository.class);
		MapSession stored = new MapSession(session.getId());
		stored.setAttribute(CONTEXT_KEY, session.getAttribute(CONTEXT_KEY));
		when(repository.findById(session.getId())).thenReturn(stored);
		return repository;
	}

	@Test
	@DisplayName("인증된 본인 세션으로 연결하면 60초 제한과 ready 신호를 설정한다")
	void opensAuthenticatedConnection() {
		MockHttpSession session = authenticatedSession(1L);

		SseEmitter emitter = registry.open(1L, session);

		EmitterProbe probe = probe(emitter);

		assertThat(probe.timeoutMillis).isEqualTo(60_000L);
		assertThat(probe.sent).hasSize(1);

		SentEvent ready = probe.sent.getFirst();

		assertThat(ready.wireText()).contains("event:ready", "retry:3000");

		assertThat(ready.parts()).contains(Map.of("connected", true));
	}

	@Test
	@DisplayName("같은 고객의 여러 탭에는 알림을 전달하고 다른 고객에게는 전달하지 않는다")
	void isolatesNotificationsByCustomer() {
		MockHttpSession firstSession = authenticatedSession(1L);
		MockHttpSession secondSession = authenticatedSession(2L);

		SseEmitter firstTab = registry.open(1L, firstSession);
		SseEmitter secondTab = registry.open(1L, firstSession);
		SseEmitter otherCustomer = registry.open(2L, secondSession);

		clearSent();

		registry.sendNotification(1L, SIGNAL);

		assertNotification(firstTab);
		assertNotification(secondTab);

		assertThat(probe(otherCustomer).sent).isEmpty();
	}

	@Test
	@DisplayName("연결하지 않은 고객에게 알림을 전달해도 예외나 새 연결을 만들지 않는다")
	void skipsDisconnectedCustomer() {
		assertThatCode(() -> registry.sendNotification(1L, SIGNAL)).doesNotThrowAnyException();

		assertThat(emitterConstruction.constructed()).isEmpty();
	}

	@Test
	@DisplayName("하트비트는 연결된 고객에게 주석 이벤트로 전달한다")
	void sendsHeartbeat() {
		SseEmitter emitter = registry.open(1L, authenticatedSession(1L));

		clearSent();

		registry.heartbeat();

		assertThat(probe(emitter).sent).singleElement()
			.satisfies(event -> assertThat(event.wireText()).contains(":heartbeat"));
	}

	@Test
	@DisplayName("특정 세션을 닫으면 같은 고객의 다른 로그인 세션은 유지한다")
	void closesOnlyMatchingSession() {
		MockHttpSession firstSession = authenticatedSession(1L);
		MockHttpSession secondSession = authenticatedSession(1L);

		SseEmitter firstTab = registry.open(1L, firstSession);
		SseEmitter secondTab = registry.open(1L, firstSession);
		SseEmitter anotherLogin = registry.open(1L, secondSession);

		clearSent();

		registry.closeSession(firstSession.getId());
		registry.sendNotification(1L, SIGNAL);

		verify(firstTab).complete();
		verify(secondTab).complete();
		verify(anotherLogin, never()).complete();

		assertThat(probe(firstTab).sent).isEmpty();
		assertThat(probe(secondTab).sent).isEmpty();

		assertNotification(anotherLogin);
	}

	@Test
	@DisplayName("고객 연결을 모두 닫아도 다른 고객의 연결은 유지한다")
	void closesOnlyMatchingCustomer() {
		SseEmitter first = registry.open(1L, authenticatedSession(1L));
		SseEmitter second = registry.open(1L, authenticatedSession(1L));
		SseEmitter other = registry.open(2L, authenticatedSession(2L));

		clearSent();

		registry.closeCustomer(1L);

		registry.sendNotification(1L, SIGNAL);
		registry.sendNotification(2L, SIGNAL);

		verify(first).complete();
		verify(second).complete();
		verify(other, never()).complete();

		assertThat(probe(first).sent).isEmpty();
		assertThat(probe(second).sent).isEmpty();

		assertNotification(other);
	}

	@ParameterizedTest
	@ValueSource(strings = {"invalidate", "remove-context", "change-customer"})
	@DisplayName("세션 무효화·인증 제거·고객 변경 후에는 전송하지 않고 연결을 닫는다")
	void stopsSendingAfterSessionAuthenticationChanges(String change) {
		MockHttpSession session = authenticatedSession(1L);
		SseEmitter emitter = registry.open(1L, session);

		clearSent();

		switch (change) {
			case "invalidate" -> session.invalidate();
			case "remove-context" -> session.removeAttribute(CONTEXT_KEY);
			case "change-customer" -> session.setAttribute(CONTEXT_KEY, contextFor(2L));
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		registry.sendNotification(1L, SIGNAL);
		registry.heartbeat();

		assertThat(probe(emitter).sent).isEmpty();
		verify(emitter).complete();
	}

	@Test
	@DisplayName("무효화된 세션은 하트비트만 실행되어도 연결에서 제거한다")
	void heartbeatRemovesInvalidatedSession() {
		MockHttpSession session = authenticatedSession(1L);
		SseEmitter emitter = registry.open(1L, session);

		clearSent();
		session.invalidate();

		registry.heartbeat();

		assertThat(probe(emitter).sent).isEmpty();
		verify(emitter).complete();
	}

	@Test
	@DisplayName("한 연결의 전송 실패가 같은 고객의 다른 연결 전송을 막지 않는다")
	void removesFailedConnectionWithoutFailingOtherConnections() throws Exception {

		MockHttpSession session = authenticatedSession(1L);

		SseEmitter broken = registry.open(1L, session);
		SseEmitter healthy = registry.open(1L, session);

		clearSent();

		doThrow(new IOException("테스트 연결 끊김")).when(broken).send(any(SseEmitter.SseEventBuilder.class));

		assertThatCode(() -> registry.sendNotification(1L, SIGNAL)).doesNotThrowAnyException();

		verify(broken).complete();
		assertNotification(healthy);

		clearSent();

		registry.sendNotification(1L, SIGNAL);

		assertThat(probe(broken).sent).isEmpty();
		assertNotification(healthy);
	}

	@ParameterizedTest
	@ValueSource(strings = {"completion", "timeout", "error"})
	@DisplayName("완료·타임아웃·오류 콜백 후에는 해당 연결에 전송하지 않는다")
	void removesConnectionAfterCallback(String callback) {
		SseEmitter emitter = registry.open(1L, authenticatedSession(1L));

		clearSent();

		EmitterProbe probe = probe(emitter);

		switch (callback) {
			case "completion" -> probe.completion.run();
			case "timeout" -> probe.timeout.run();
			case "error" -> probe.error.accept(new IOException("테스트 오류"));
			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		registry.sendNotification(1L, SIGNAL);
		registry.heartbeat();

		assertThat(probe.sent).isEmpty();
	}

	@Test
	@DisplayName("고객당 다섯 연결까지 허용하고 닫힌 자리에는 다시 연결할 수 있다")
	void enforcesCustomerConnectionLimit() {
		MockHttpSession session = authenticatedSession(1L);
		SseEmitter first = registry.open(1L, session);

		for (int index = 0; index < 4; index++) {
			registry.open(1L, session);
		}

		assertHttpStatus(() -> registry.open(1L, session), 429);

		registry.closeSession(session.getId());

		SseEmitter reopened = registry.open(1L, session);

		assertThat(reopened).isNotSameAs(first);
		assertThat(probe(reopened).sent).hasSize(1);
	}

	@Test
	@DisplayName("전체 연결 한도를 지키고 중복 정리 콜백으로 허용 개수가 늘어나지 않는다")
	void enforcesGlobalLimitAndReleasesCapacityOnce() {
		MockHttpSession firstSession = authenticatedSession(1L);
		SseEmitter first = registry.open(1L, firstSession);

		for (int tab = 1; tab < 5; tab++) {
			registry.open(1L, firstSession);
		}

		// 고객별 제한 실패가 전체 연결 슬롯을 누수시키지 않아야 한다.
		for (int attempt = 0; attempt < 3; attempt++) {
			assertHttpStatus(() -> registry.open(1L, firstSession), 429);
		}

		// 총 200명 × 고객별 5개 = 1000개 연결.
		for (long customerId = 2; customerId <= 200; customerId++) {
			MockHttpSession session = authenticatedSession(customerId);

			for (int tab = 0; tab < 5; tab++) {
				registry.open(customerId, session);
			}
		}

		MockHttpSession nextSession = authenticatedSession(201L);

		assertHttpStatus(() -> registry.open(201L, nextSession), 429);

		EmitterProbe firstProbe = probe(first);

		// 동일 연결의 여러 콜백이 겹쳐도 슬롯은 한 번만 반환해야 한다.
		firstProbe.completion.run();
		firstProbe.timeout.run();
		firstProbe.error.accept(new IOException("중복 정리 콜백"));

		registry.open(201L, nextSession);

		// 반환된 한 자리를 사용했으므로 다시 전체 한도에 도달한다.
		assertHttpStatus(() -> registry.open(201L, nextSession), 429);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(longs = {0L, -1L})
	@DisplayName("유효한 고객 ID가 없으면 연결 생성 전에 401로 거절한다")
	void rejectsInvalidCustomerId(Long customerId) {
		MockHttpSession session = authenticatedSession(1L);

		assertHttpStatus(() -> registry.open(customerId, session), 401);

		assertThat(emitterConstruction.constructed()).isEmpty();
	}

	@Test
	@DisplayName("세션이 없으면 401로 거절한다")
	void rejectsMissingSession() {
		assertHttpStatus(() -> registry.open(1L, null), 401);

		assertThat(emitterConstruction.constructed()).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"missing-context", "missing-authentication", "unauthenticated", "wrong-principal",
		"missing-role", "other-customer", "invalidated"})
	@DisplayName("본인 고객 인증과 권한을 확인할 수 없는 세션은 연결을 거절한다")
	void rejectsInvalidSessionAuthentication(String invalidCase) {
		MockHttpSession session = authenticatedSession(1L);
		CustomerPrincipal principal = new CustomerPrincipal(TestFixtures.customer(1L));

		SecurityContext context = SecurityContextHolder.createEmptyContext();

		switch (invalidCase) {
			case "missing-context" -> session.removeAttribute(CONTEXT_KEY);

			case "missing-authentication" -> session.setAttribute(CONTEXT_KEY, context);

			case "unauthenticated" -> {
				context.setAuthentication(UsernamePasswordAuthenticationToken.unauthenticated(principal, null));
				session.setAttribute(CONTEXT_KEY, context);
			}

			case "wrong-principal" -> {
				context.setAuthentication(
					UsernamePasswordAuthenticationToken.authenticated("unexpected-principal", null,
						List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
				session.setAttribute(CONTEXT_KEY, context);
			}

			case "missing-role" -> {
				context.setAuthentication(
					UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
				session.setAttribute(CONTEXT_KEY, context);
			}

			case "other-customer" -> session.setAttribute(CONTEXT_KEY, contextFor(2L));

			case "invalidated" -> session.invalidate();

			default -> throw new IllegalArgumentException("잘못된 테스트 입력");
		}

		assertHttpStatus(() -> registry.open(1L, session), 401);

		assertThat(emitterConstruction.constructed()).isEmpty();
	}

	private MockHttpSession authenticatedSession(long customerId) {
		MockHttpSession session = new MockHttpSession();
		session.setAttribute(CONTEXT_KEY, contextFor(customerId));
		return session;
	}

	private SecurityContext contextFor(long customerId) {
		CustomerPrincipal principal = new CustomerPrincipal(TestFixtures.customer(customerId));

		SecurityContext context = SecurityContextHolder.createEmptyContext();

		context.setAuthentication(
			UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));

		return context;
	}

	private void clearSent() {
		probes.values().forEach(probe -> probe.sent.clear());
	}

	private EmitterProbe probe(SseEmitter emitter) {
		return probes.get(emitter);
	}

	private void assertNotification(SseEmitter emitter) {
		assertThat(probe(emitter).sent).singleElement().satisfies(event -> {
			assertThat(event.wireText()).contains("event:notification", "id:" + SIGNAL.notificationRef());

			assertThat(event.parts()).contains(SIGNAL);
		});
	}

	private void assertHttpStatus(Runnable action, int expectedStatus) {
		assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
			exception -> assertThat(exception.getStatusCode().value()).isEqualTo(expectedStatus));
	}

	private static final class EmitterProbe {

		private Long timeoutMillis;

		private Runnable completion = () -> {
		};

		private Runnable timeout = () -> {
		};

		private Consumer<Throwable> error = exception -> {
		};

		private final List<SentEvent> sent = new ArrayList<>();
	}

	private record SentEvent(List<Object> parts) {

		private String wireText() {
			return parts.stream()
				.filter(String.class::isInstance)
				.map(String.class::cast)
				.collect(Collectors.joining());
		}
	}
}