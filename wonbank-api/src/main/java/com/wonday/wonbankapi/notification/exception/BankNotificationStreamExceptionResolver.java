package com.wonday.wonbankapi.notification.exception;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@NullMarked
public class BankNotificationStreamExceptionResolver implements HandlerExceptionResolver {

	private static final String PATH = "/api/notifications/stream";

	@Override
	public @Nullable ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
		@Nullable Object handler, Exception exception) {
		if (!(exception instanceof HttpMediaTypeNotAcceptableException)) {
			return null;
		}

		String path = request.getRequestURI().substring(request.getContextPath().length());

		if (!PATH.equals(path) || response.isCommitted()) {
			return null;
		}

		response.setStatus(HttpStatus.NOT_ACCEPTABLE.value());
		response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
		response.setContentLength(0);

		return new ModelAndView();
	}
}