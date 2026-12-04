package com.wonday.wonbankapi.notification.sse;

import org.jspecify.annotations.NullMarked;

import jakarta.servlet.http.HttpSessionEvent;
import jakarta.servlet.http.HttpSessionIdListener;
import jakarta.servlet.http.HttpSessionListener;
import lombok.RequiredArgsConstructor;

@NullMarked
@RequiredArgsConstructor
public class BankNotificationSessionListener
	implements HttpSessionListener, HttpSessionIdListener {

	private final BankNotificationSseRegistry registry;

	@Override
	public void sessionDestroyed(HttpSessionEvent event) {
		registry.closeSession(event.getSession().getId());
	}

	@Override
	public void sessionIdChanged(
		HttpSessionEvent event,
		String oldSessionId
	) {
		registry.closeSession(oldSessionId);
	}
}