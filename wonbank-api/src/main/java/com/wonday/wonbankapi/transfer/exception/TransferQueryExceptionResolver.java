package com.wonday.wonbankapi.transfer.exception;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@NullMarked
public class TransferQueryExceptionResolver implements HandlerExceptionResolver {

	private static final String PREFIX = "/api/transfers/";

	@Override
	public @Nullable ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
		@Nullable Object handler, Exception exception) {
		if (!(exception instanceof HttpMediaTypeNotAcceptableException) || !HttpMethod.GET.matches(
			request.getMethod())) {
			return null;
		}

		String path = request.getRequestURI().substring(request.getContextPath().length());

		if (!path.startsWith(PREFIX)) {
			return null;
		}

		String reference = path.substring(PREFIX.length());

		if (reference.isEmpty() || reference.contains("/") || response.isCommitted()) {
			return null;
		}

		// sendError()를 호출하지 않아 /error 재디스패치를 방지한다.
		response.setStatus(HttpStatus.NOT_ACCEPTABLE.value());
		response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
		response.setContentLength(0);

		return new ModelAndView();
	}
}