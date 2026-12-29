package com.bestellsystem;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

@Component
class PinAuthentication {
	private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
	private final Map<String, Station> stations;
	private final Clock clock;

	PinAuthentication(@Value("${PIN_F_HASH:}") String women, @Value("${PIN_M_HASH:}") String men,
			@Value("${PIN_GRILL_HASH:}") String grill, Clock clock) {
		this.clock = clock;
		stations = Map.of("F", new Station(women), "M", new Station(men), "GRILL", new Station(grill));
	}

	Authentication authenticate(Authentication request) {
		String role = request.getName();
		String pin = (String) request.getCredentials();
		Station station = stations.get(role);
		if (station == null) {
			throw new BadCredentialsException("Ungültige Anmeldung");
		}
		station.verify(pin);
		return UsernamePasswordAuthenticationToken.authenticated(role, null,
				List.of(new SimpleGrantedAuthority("ROLE_" + role)));
	}

	static class RateLimited extends LockedException {
		final long seconds;

		RateLimited(long remainingMillis) {
			super("PIN-Anmeldung vorübergehend gesperrt");
			seconds = (remainingMillis + 999) / 1000;
		}
	}

	// Serialize checks for a single station, so parallel requests share the same limit.
	private class Station {
		private final String hash;
		private int failures;
		private long resetAt;

		Station(String hash) {
			this.hash = hash;
		}

		synchronized void verify(String pin) {
			long now = clock.millis();
			if (now >= resetAt) {
				failures = 0;
			}
			if (failures >= 5) {
				throw new RateLimited(resetAt - now);
			}
			if (hash.isBlank() || !pin.matches("[0-9]{6}") || !encoder.matches(pin, hash)) {
				failures++;
				resetAt = now + 60_000;
				throw new BadCredentialsException("Ungültige Anmeldung");
			}
			failures = 0;
		}
	}
}
