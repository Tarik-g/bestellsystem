package com.bestellsystem;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
		properties = "spring.datasource.url=jdbc:h2:mem:session-tests")
class SessionApiTests {
	@DynamicPropertySource
	static void credentials(DynamicPropertyRegistry registry) {
		var encoder = new BCryptPasswordEncoder(4);
		registry.add("app.admin.password-hash", () -> encoder.encode("test-password"));
		registry.add("PIN_F_HASH", () -> encoder.encode("012345"));
		registry.add("PIN_M_HASH", () -> encoder.encode("234567"));
		registry.add("PIN_GRILL_HASH", () -> encoder.encode("345678"));
	}

	@LocalServerPort int port;
	@MockitoBean Clock clock;
	private static final AtomicLong TIME = new AtomicLong();

	@BeforeEach
	void startInFreshTimeWindow() {
		TIME.addAndGet(120_000);
		when(clock.millis()).thenAnswer(invocation -> TIME.get());
	}

	@Autowired ObjectMapper json;
	private final HttpClient client = HttpClient.newBuilder()
			.cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();

	@AfterEach
	void closeClient() throws Exception {
		try (client) {
			post("/api/logout", "");
		}
	}

	@ParameterizedTest
	@CsvSource({"F,012345,M,234567", "M,234567,F,012345"})
	void secondPhoneCanUseTheOtherRegisterButMustWaitForLogoutToTakeOver(
			String role, String pin, String otherRole, String otherPin) throws Exception {
		assertThat(login(role, pin).statusCode()).isEqualTo(204);
		try (var second = HttpClient.newBuilder()
				.cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build()) {
			String form = "role=" + role + "&pin=" + pin;
			assertThat(post(second, "/api/pin/login", form).statusCode()).isEqualTo(409);
			assertThat(second.send(request("/api/session").GET().build(), HttpResponse.BodyHandlers.discarding())
					.statusCode()).isEqualTo(401);
			assertThat(post(second, "/api/pin/login", "role=" + otherRole + "&pin=" + otherPin).statusCode())
					.isEqualTo(204);
			post(second, "/api/logout", "");
			assertThat(get("/api/session").statusCode()).isEqualTo(200);
			post("/api/logout", "");
			assertThat(post(second, "/api/pin/login", form).statusCode()).isEqualTo(204);
			post(second, "/api/logout", "");
		}
	}

	@ParameterizedTest
	@CsvSource({"F,012345", "M,234567", "GRILL,345678"})
	void pinStartsSessionForTheSelectedRole(String role, String pin) throws Exception {
		assertThat(login(role, pin).statusCode()).isEqualTo(204);
		var session = get("/api/session");
		assertThat(session.statusCode()).isEqualTo(200);
		assertThat(json.readTree(session.body()).get("role").asString()).isEqualTo(role);
	}

	@Test
	void adminSessionShowsAdminRole() throws Exception {
		assertThat(post("/api/admin/login", "username=admin&password=test-password").statusCode()).isEqualTo(204);
		assertThat(json.readTree(get("/api/session").body()).get("role").asString()).isEqualTo("ADMIN");
	}

	@ParameterizedTest
	@CsvSource({"F,234567", "M,012345", "GRILL,012345", "ADMIN,012345", "X,000000", "F,12345", "F,1234567"})
	void wrongPinOrRoleNeverStartsASession(String role, String pin) throws Exception {
		assertThat(login(role, pin).statusCode()).isEqualTo(401);
		assertThat(get("/api/session").statusCode()).isEqualTo(401);
	}

	@Test
	void stationCannotWriteProductsOrReadAdminCatalog() throws Exception {
		assertThat(login("M", "234567").statusCode()).isEqualTo(204);
		assertThat(get("/api/admin/products").statusCode()).isEqualTo(403);
		assertThat(post("/api/admin/products", "").statusCode()).isEqualTo(403);
	}

	@Test
	void logoutClearsTheRoleAndSession() throws Exception {
		assertThat(login("F", "012345").statusCode()).isEqualTo(204);
		assertThat(post("/api/logout", "").statusCode()).isEqualTo(204);
		assertThat(get("/api/session").statusCode()).isEqualTo(401);
	}

	@Test
	void repeatedFailuresBlockOnlyTheAffectedStation() throws Exception {
		for (int i = 0; i < 5; i++) {
			assertThat(login("GRILL", "999999").statusCode()).isEqualTo(401);
		}
		var locked = login("GRILL", "345678");
		assertThat(locked.statusCode()).isEqualTo(429);
		assertThat(locked.headers().firstValue("Retry-After")).isPresent();
		assertThat(login("F", "012345").statusCode()).isEqualTo(204);
		post("/api/logout", "");
		TIME.addAndGet(60_000);
		assertThat(login("GRILL", "345678").statusCode()).isEqualTo(204);
	}

	@Test
	void pinLoginRequiresCsrfEvenBeforeSigningIn() throws Exception {
		var request = request("/api/pin/login").header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString("role=F&pin=012345")).build();
		assertThat(client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(403);
		assertThat(get("/api/session").statusCode()).isEqualTo(401);
	}

	@Test
	void pinCannotBeUsedOnTheAdminLogin() throws Exception {
		assertThat(post("/api/admin/login", "username=F&password=012345").statusCode()).isEqualTo(401);
		assertThat(get("/api/session").statusCode()).isEqualTo(401);
	}

	private HttpResponse<String> login(String role, String pin) throws Exception {
		return post("/api/pin/login", "role=" + role + "&pin=" + pin);
	}

	private HttpResponse<String> post(String path, String form) throws Exception {
		return post(client, path, form);
	}

	private HttpResponse<String> post(HttpClient client, String path, String form) throws Exception {
		var csrf = json.readTree(client.send(request("/api/csrf").GET().build(), HttpResponse.BodyHandlers.ofString()).body());
		return client.send(request(path)
				.header(csrf.get("headerName").asString(), csrf.get("token").asString())
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
	}

	private HttpResponse<String> get(String path) throws Exception {
		return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
	}
}
