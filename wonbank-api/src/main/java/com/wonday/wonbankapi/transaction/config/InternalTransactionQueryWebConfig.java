package com.wonday.wonbankapi.transaction.config;

import java.util.List;

import org.jspecify.annotations.NullMarked;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.wonday.wonbankapi.transaction.exception.InternalTransactionQueryExceptionResolver;

@Configuration(proxyBeanMethods = false)
@NullMarked
public class InternalTransactionQueryWebConfig implements WebMvcConfigurer {

	@Override
	public void extendHandlerExceptionResolvers(List<HandlerExceptionResolver> resolvers) {
		// 기본 예외 처리기가 sendError()를 호출하기 전에 처리한다.
		resolvers.add(0, new InternalTransactionQueryExceptionResolver());
	}
}