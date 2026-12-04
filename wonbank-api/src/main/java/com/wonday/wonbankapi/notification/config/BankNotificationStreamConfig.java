package com.wonday.wonbankapi.notification.config;

import java.util.List;

import org.jspecify.annotations.NullMarked;
import org.springframework.boot.web.servlet.ServletListenerRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.wonday.wonbankapi.notification.exception.BankNotificationStreamExceptionResolver;
import com.wonday.wonbankapi.notification.sse.BankNotificationSessionListener;
import com.wonday.wonbankapi.notification.sse.BankNotificationSseRegistry;

@Configuration(proxyBeanMethods = false)
@NullMarked
public class BankNotificationStreamConfig implements WebMvcConfigurer {

	@Bean
	public ServletListenerRegistrationBean<BankNotificationSessionListener> bankNotificationSessionListener(
		BankNotificationSseRegistry registry) {
		return new ServletListenerRegistrationBean<>(new BankNotificationSessionListener(registry));
	}

	@Override
	public void extendHandlerExceptionResolvers(List<HandlerExceptionResolver> resolvers) {
		resolvers.add(0, new BankNotificationStreamExceptionResolver());
	}
}