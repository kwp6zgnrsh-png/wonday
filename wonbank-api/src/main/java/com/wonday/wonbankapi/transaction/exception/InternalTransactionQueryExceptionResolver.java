package com.wonday.wonbankapi.transaction.exception;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@NullMarked
public class InternalTransactionQueryExceptionResolver implements HandlerExceptionResolver {

	private static final String PREFIX = "/api/internal/transactions";

	@Override
	public @Nullable ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
		@Nullable Object handler, Exception exception) {
		if (!(exception instanceof HttpMediaTypeNotAcceptableException)) {
			return null;
		}

		String path = request.getRequestURI().substring(request.getContextPath().length());

		if (!path.equals(PREFIX) && !path.startsWith(PREFIX + "/")) {
			return null;
		}

		if (response.isCommitted()) {
			return null;
		}

		// sendError()를 사용하지 않아 /error 재디스패치를 방지한다.
		response.setStatus(HttpStatus.NOT_ACCEPTABLE.value());

		response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());

		response.setContentLength(0);

		// 빈 ModelAndView는 예외 처리가 완료됐음을 의미한다.
		return new ModelAndView();
	}
}