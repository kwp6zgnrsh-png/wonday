package com.wonday.wonbankapi.salary.config;

import java.util.List;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/* kwp6zgnrsh */
@Configuration(proxyBeanMethods = false)
@NullMarked
public class SalaryPaymentResolutionWebConfig implements WebMvcConfigurer {

	@Override
	public void extendHandlerExceptionResolvers(List<HandlerExceptionResolver> resolvers) {
		resolvers.add(0, this::resolveMediaTypeException);
	}

	private @Nullable ModelAndView resolveMediaTypeException(HttpServletRequest request, HttpServletResponse response,
		@Nullable Object handler, Exception exception) {
		String path = request.getRequestURI().substring(request.getContextPath().length());

		if (!"POST".equals(request.getMethod()) || !"/api/internal/salary-payments/resolve".equals(path)
			|| response.isCommitted()) {
			return null;
		}

		HttpStatus status;

		if (exception instanceof HttpMediaTypeNotAcceptableException) {
			status = HttpStatus.NOT_ACCEPTABLE;
		} else if (exception instanceof HttpMediaTypeNotSupportedException) {
			status = HttpStatus.UNSUPPORTED_MEDIA_TYPE;
		} else {
			return null;
		}

		response.setStatus(status.value());
		response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
		response.setContentLength(0);

		return new ModelAndView();
	}
}