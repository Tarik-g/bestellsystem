package com.bestellsystem;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSessionBindingEvent;
import jakarta.servlet.http.HttpSessionBindingListener;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.session.SessionAuthenticationException;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.stereotype.Component;

@Component
class RegisterSessions implements SessionAuthenticationStrategy {
	private final ConcurrentMap<String, Reservation> occupied = new ConcurrentHashMap<>();

	@Override
	public void onAuthentication(Authentication auth, HttpServletRequest request, HttpServletResponse response) {
		String register = auth.getName();
		if (!register.equals("F") && !register.equals("M")) {
			return;
		}
		var reservation = new Reservation(register);
		if (occupied.putIfAbsent(register, reservation) != null) {
			throw new SessionAuthenticationException("Kasse bereits belegt");
		}
		try {
			request.getSession().setAttribute(RegisterSessions.class.getName(), reservation);
		} catch (RuntimeException error) {
			occupied.remove(register, reservation);
			throw error;
		}
	}

	// Both explicit logout and servlet session expiry unbind the reservation.
	private class Reservation implements HttpSessionBindingListener {
		private final String register;

		Reservation(String register) {
			this.register = register;
		}

		@Override
		public void valueUnbound(HttpSessionBindingEvent event) {
			occupied.remove(register, this);
		}
	}
}
