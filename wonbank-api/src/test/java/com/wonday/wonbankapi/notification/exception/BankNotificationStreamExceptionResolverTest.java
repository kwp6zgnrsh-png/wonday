package com.wonday.wonbankapi.notification.exception;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.io.IOException;
import java.net.SocketException;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.wonday.wonbankapi.notification.api.BankNotificationStreamApi;
import com.wonday.wonbankapi.notification.service.BankNotificationStreamService;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;

@DisplayName("은행 SSE 오류 응답·연결 종료 처리")
class BankNotificationStreamExceptionResolverTest {
	private final BankNotificationStreamExceptionResolver resolver = new BankNotificationStreamExceptionResolver();

	private MockHttpServletRequest streamRequest(boolean started) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/notifications/stream");
		if (started) request.setAttribute(BankNotificationStreamExceptionResolver.STREAM_STARTED_ATTRIBUTE, true);
		return request;
	}

	@Test
	@DisplayName("시작된 스트림 타임아웃·끊김·사용 불가 응답은 JSON 대신 빈 응답으로 정리한다")
	void expectedDisconnectDoesNotWriteJson() throws Exception {
		for (Exception exception : List.of(new AsyncRequestTimeoutException(), new SocketException("Broken pipe"),
			new AsyncRequestNotUsableException("Response already completed"))) {
			MockHttpServletResponse response = new MockHttpServletResponse();
			response.setContentType("text/event-stream");
			assertThat(resolver.resolveException(streamRequest(true), response, null, exception)).isNotNull();
			assertThat(response.getStatus()).isEqualTo(200);
			assertThat(response.getContentType()).isEqualTo("text/event-stream");
			assertThat(response.getContentAsByteArray()).isEmpty();
		}
	}

	@Test
	@DisplayName("이미 전송한 SSE 본문·상태·콘텐츠 형식은 연결 종료 때 덮어쓰지 않는다")
	void committedStreamIsPreserved() throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		response.setContentType("text/event-stream");
		response.getWriter().write("event: ready\ndata: {}\n\n"); response.flushBuffer();
		assertThat(resolver.resolveException(streamRequest(true), response, null, new AsyncRequestTimeoutException())).isNotNull();
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getContentType()).startsWith("text/event-stream");
		assertThat(response.getContentAsString()).isEqualTo("event: ready\ndata: {}\n\n");
	}

	@Test
	@DisplayName("실제 MVC 비동기 재진입의 타임아웃도 text/event-stream에 JSON을 쓰지 않고 끝난다")
	void asyncDispatchDoesNotTryJsonConversion() throws Exception {
		BankNotificationStreamService service = mock(BankNotificationStreamService.class);
		SseEmitter emitter = new SseEmitter(60_000L);
		when(service.subscribe(any(), any())).thenReturn(emitter);
		var mvc = MockMvcBuilders.standaloneSetup(new BankNotificationStreamApi(service))
			.setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
			.setControllerAdvice(new BankNotificationStreamErrorHandler())
			.setHandlerExceptionResolvers(resolver).build();
		var started = mvc.perform(get("/api/notifications/stream").accept("text/event-stream"))
			.andExpect(request().asyncStarted()).andReturn();
		emitter.completeWithError(new AsyncRequestTimeoutException());
		mvc.perform(asyncDispatch(started)).andExpect(status().isOk())
			.andExpect(content().contentType("text/event-stream"))
			.andExpect(content().string(""));
	}

	@Test
	@DisplayName("실제 스트림 내부 오류는 ERROR 로그 한 번을 남기고 JSON 변환으로 재실패하지 않는다")
	void internalFailureIsLoggedOnce() throws Exception {
		Logger logger = (Logger)LoggerFactory.getLogger(BankNotificationStreamExceptionResolver.class);
		ListAppender<ILoggingEvent> appender = new ListAppender<>(); appender.start(); logger.addAppender(appender);
		try {
			MockHttpServletResponse response = new MockHttpServletResponse(); response.setContentType("text/event-stream");
			assertThat(resolver.resolveException(streamRequest(true), response, null, new IOException("Internal stream failure"))).isNotNull();
			assertThat(response.getStatus()).isEqualTo(500);
			assertThat(response.getContentAsByteArray()).isEmpty();
			assertThat(appender.list).singleElement().satisfies(event -> {
				assertThat(event.getLevel()).isEqualTo(Level.ERROR);
				assertThat(event.getThrowableProxy().getClassName()).isEqualTo(IOException.class.getName());
			});
		} finally { logger.detachAppender(appender); appender.stop(); }
	}

	@Test
	@DisplayName("시작 전 인증·연결 한도 오류는 기존 JSON 오류 처리기로 넘긴다")
	void preStreamRejectionsRemainUnchanged() {
		for (HttpStatus status : List.of(HttpStatus.UNAUTHORIZED, HttpStatus.FORBIDDEN, HttpStatus.TOO_MANY_REQUESTS)) {
			assertThat(resolver.resolveException(streamRequest(false), new MockHttpServletResponse(), null,
				new ResponseStatusException(status))).isNull();
		}
	}

	@Test
	@DisplayName("기존 미지원 Accept 응답은 본문 없는 406을 유지하고 다른 API에는 적용하지 않는다")
	void unsupportedMediaAndOtherApis() {
		MockHttpServletResponse response = new MockHttpServletResponse();
		assertThat(resolver.resolveException(streamRequest(false), response, null, new HttpMediaTypeNotAcceptableException("unsupported"))).isNotNull();
		assertThat(response.getStatus()).isEqualTo(406);
		MockHttpServletRequest other = new MockHttpServletRequest("GET", "/api/accounts");
		assertThat(resolver.resolveException(other, new MockHttpServletResponse(), null, new AsyncRequestTimeoutException())).isNull();
	}
}
