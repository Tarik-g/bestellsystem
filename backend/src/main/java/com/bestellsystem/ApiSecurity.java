package com.bestellsystem;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.session.SessionAuthenticationException;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
class ApiSecurity {
	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

	@Bean
	InMemoryUserDetailsManager admins(@Value("${app.admin.password-hash:}") String hash) {
		var users = new InMemoryUserDetailsManager();
		if (!hash.isBlank()) {
			users.createUser(User.withUsername("admin").password("{bcrypt}" + hash).roles("ADMIN").build());
		}
		return users;
	}

	@Bean
	@Order(1)
	SecurityFilterChain stations(HttpSecurity http, PinAuthentication pins, RegisterSessions registers) throws Exception {
		return http.securityMatcher("/api/pin/**", "/api/logout")
				.sessionManagement(session -> session.addSessionAuthenticationStrategy(registers))
				.authenticationManager(pins::authenticate)
				.logout(logout -> logout.logoutUrl("/api/logout")
						.logoutSuccessHandler((req, res, user) -> res.setStatus(204)))
				.authorizeHttpRequests(auth -> auth.anyRequest().denyAll())
				.formLogin(login -> login.loginProcessingUrl("/api/pin/login")
						.usernameParameter("role").passwordParameter("pin")
						.successHandler((req, res, user) -> res.setStatus(204))
						.failureHandler((req, res, error) -> {
							if (error instanceof SessionAuthenticationException) {
								res.setStatus(409);
							} else if (error instanceof PinAuthentication.RateLimited limited) {
								res.setHeader("Retry-After", Long.toString(limited.seconds));
								res.setStatus(429);
							} else {
								res.setStatus(401);
							}
						}))
				.build();
	}

	@Bean
	SecurityFilterChain api(HttpSecurity http, ObjectMapper json) throws Exception {
		return http.securityMatcher("/api/**")
				.authorizeHttpRequests(auth -> auth
						.requestMatchers("/api/products", "/api/csrf").permitAll()
						.requestMatchers("/api/session").authenticated()
						.requestMatchers("/api/grill/orders", "/api/grill/orders/*/complete",
								"/api/grill/quantities").hasRole("GRILL")
						.requestMatchers("/api/orders/live").hasAnyRole("F", "M", "GRILL")
						.requestMatchers("/api/orders/finished", "/api/orders/finished/*/seen").hasRole("F")
						.requestMatchers("/api/orders").hasAnyRole("F", "M")
						.requestMatchers("/api/admin/**").hasRole("ADMIN")
						.anyRequest().denyAll())
				.formLogin(login -> login.loginProcessingUrl("/api/admin/login")
						.successHandler((req, res, user) -> res.setStatus(204))
						.failureHandler((req, res, error) -> res.setStatus(401)))
				.logout(logout -> logout.logoutUrl("/api/admin/logout")
						.logoutSuccessHandler((req, res, user) -> res.setStatus(204)))
				.exceptionHandling(errors -> errors
						.authenticationEntryPoint((req, res, error) -> res.setStatus(401))
						.accessDeniedHandler((req, res, error) -> {
							String detail = error instanceof CsrfException
									? "Der CSRF-Token fehlt oder ist ungültig."
									: "Diese Aktion ist für deine Rolle nicht erlaubt.";
							res.setStatus(403);
							res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
							json.writeValue(res.getOutputStream(), ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, detail));
						}))
				.build();
	}
}

@RestController
class SessionController {
	record Session(String role) {}

	@GetMapping("/api/session")
	Session session(Authentication authentication) {
		return authentication.getAuthorities().stream()
				.map(authority -> authority.getAuthority())
				.filter(name -> name.startsWith("ROLE_"))
				.map(name -> new Session(name.substring("ROLE_".length())))
				.findFirst().orElseThrow();
	}

	@GetMapping("/api/csrf")
	CsrfToken csrf(CsrfToken token) {
		return token;
	}
}
