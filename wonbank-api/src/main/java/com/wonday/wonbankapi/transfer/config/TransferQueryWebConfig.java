package com.wonday.wonbankapi.transfer.config;

import java.util.List;

import org.jspecify.annotations.NullMarked;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.wonday.wonbankapi.transfer.exception.TransferQueryExceptionResolver;

@Configuration(proxyBeanMethods = false)
@NullMarked
public class TransferQueryWebConfig implements WebMvcConfigurer {

	@Override
	public void extendHandlerExceptionResolvers(List<HandlerExceptionResolver> resolvers) {
		resolvers.add(0, new TransferQueryExceptionResolver());
	}
}