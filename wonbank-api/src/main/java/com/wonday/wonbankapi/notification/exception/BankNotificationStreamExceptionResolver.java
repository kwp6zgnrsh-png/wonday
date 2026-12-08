package com.wonday.wonbankapi.notification.exception;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.util.DisconnectedClientHelper;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@NullMarked
public class BankNotificationStreamExceptionResolver implements HandlerExceptionResolver {

	public static final String STREAM_STARTED_ATTRIBUTE = BankNotificationStreamExceptionResolver.class.getName() + ".started";
	private static final Logger log = LoggerFactory.getLogger(BankNotificationStreamExceptionResolver.class);
	private static final String PATH = "/api/notifications/stream";

	@Override
	public @Nullable ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
		@Nullable Object handler, Exception exception) {
		String path = request.getRequestURI().substring(request.getContextPath().length());
		if (!PATH.equals(path)) {
			return null;
		}

		boolean started = Boolean.TRUE.equals(request.getAttribute(STREAM_STARTED_ATTRIBUTE))
			|| response.isCommitted()
			|| response.getContentType() != null && response.getContentType().startsWith("text/event-stream");
		if (started || DisconnectedClientHelper.isClientDisconnectedException(exception)) {
			if (expectedDisconnect(exception)) {
				log.debug("SSE 알림 연결 종료: exceptionType={}", exception.getClass().getSimpleName());
				if (!response.isCommitted()) {
					// 204는 EventSource의 재연결을 중단시키므로 정상 EOF인 빈 SSE 응답으로 종료한다.
					finishEmpty(response, HttpStatus.OK.value());
					response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE);
				}
			} else {
				log.error("SSE 알림 스트림 처리 실패", exception);
				if (!response.isCommitted()) finishEmpty(response, HttpStatus.INTERNAL_SERVER_ERROR.value());
			}
			// 이미 시작된 스트림에는 JSON 오류 객체나 오류 페이지를 추가하지 않는다.
			return new ModelAndView();
		}

		if (!(exception instanceof HttpMediaTypeNotAcceptableException)) {
			return null;
		}

		finishEmpty(response, HttpStatus.NOT_ACCEPTABLE.value());
		return new ModelAndView();
	}

	private static boolean expectedDisconnect(Exception exception) {
		if (DisconnectedClientHelper.isClientDisconnectedException(exception)) return true;
		Throwable cause = exception;
		for (int depth = 0; cause != null && depth < 10; depth++, cause = cause.getCause()) {
			if (cause instanceof AsyncRequestTimeoutException || cause instanceof AsyncRequestNotUsableException) return true;
		}
		return false;
	}

	private static void finishEmpty(HttpServletResponse response, int status) {
		response.resetBuffer();
		response.setStatus(status);
		response.setContentType(null);
		response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
		response.setContentLength(0);
	}
}
