package com.bestellsystem;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("postgres")
class ProductApiTests {
	@Container
	static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		String hash = new BCryptPasswordEncoder(4).encode("test-password");
		registry.add("ADMIN_PASSWORD_HASH", () -> hash);
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", postgres::getUsername);
		registry.add("spring.datasource.password", postgres::getPassword);
	}

	@LocalServerPort int port;
	@Autowired JdbcTemplate db;
	@Autowired ObjectMapper json;
	private final HttpClient client = HttpClient.newBuilder()
			.cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();

	@BeforeEach
	void resetCatalog() {
		db.update("DELETE FROM event_product");
		db.update("DELETE FROM product");
		db.update("DELETE FROM event");
	}

	@AfterEach
	void closeClient() {
		client.close();
	}

	@Test
	void adminCanSignInWithTheConfiguredPassword() throws Exception {
		assertThat(signIn("test-password")).isEqualTo(204);
	}

	private int signIn(String password) throws Exception {
		String csrf = get("/api/csrf").get("token").asString();
		var login = request("/api/admin/login")
				.header("X-CSRF-TOKEN", csrf)
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(HttpRequest.BodyPublishers.ofString("username=admin&password=" + password)).build();
		return client.send(login, HttpResponse.BodyHandlers.discarding()).statusCode();
	}

	@Test
	void registerGetsOnlyActiveOffersForTheCurrentFestivalAtTheEffectivePrice() throws Exception {
		db.update("""
				INSERT INTO event (name, start_date, end_date, active)
				VALUES ('Sommer', CURRENT_DATE, CURRENT_DATE, true), ('Winter', CURRENT_DATE, CURRENT_DATE, false)
				""");
		db.update("""
				INSERT INTO product (name, category, price_cents, active)
				VALUES ('Köfte', 'FOOD', 500, true), ('Cola', 'DRINK', 200, false), ('Tee', 'DRINK', 150, true)
				""");
		db.update("""
				INSERT INTO event_product (event_id, product_id, active, price_override_cents)
				SELECT e.id, p.id, e.name = 'Winter' OR p.name <> 'Tee', 600 FROM event e CROSS JOIN product p
				""");

		JsonNode menu = get("/api/products");
		assertThat(menu.size()).isEqualTo(1);
		assertThat(menu.get(0).get("name").asString()).isEqualTo("Köfte");
		assertThat(menu.get(0).get("category").asString()).isEqualTo("FOOD");
		assertThat(menu.get(0).get("priceCents").asInt()).isEqualTo(600);
		assertThat(menu.get(0).get("id").asLong()).isPositive();
	}

	private static final String PRODUCTS = "/api/admin/products";
	private static final String WATER = """
			{"name":"Wasser","category":"DRINK","priceCents":150,"active":true}
			""";

	@Test
	void anonymousClientCannotCreateAProductEvenWithACsrfToken() throws Exception {
		assertThat(write("POST", PRODUCTS, WATER).statusCode()).isEqualTo(401);
	}

	private HttpResponse<String> write(String method, String path, String body) throws Exception {
		String csrf = get("/api/csrf").get("token").asString();
		var request = request(path).header("X-CSRF-TOKEN", csrf)
				.header("Content-Type", "application/json")
				.method(method, HttpRequest.BodyPublishers.ofString(body)).build();
		return client.send(request, HttpResponse.BodyHandlers.ofString());
	}

	@Test
	void adminCanCreateAGlobalProductWithoutPuttingItOnSale() throws Exception {
		assertThat(signIn("test-password")).isEqualTo(204);
		var created = write("POST", PRODUCTS, WATER);
		assertThat(created.statusCode()).isEqualTo(201);
		JsonNode product = json.readTree(created.body());
		assertThat(product.get("id").asLong()).isPositive();
		assertThat(product.get("name").asString()).isEqualTo("Wasser");
		assertThat(product.get("priceCents").asInt()).isEqualTo(150);
		assertThat(get("/api/products").size()).isZero();
	}

	@Test
	void zeroPriceIsRejectedAtTheApiWithAFieldError() throws Exception {
		signIn("test-password");
		var response = write("POST", PRODUCTS, WATER.replace("150", "0"));
		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(json.readTree(response.body()).get("errors").has("priceCents")).isTrue();
	}

	@Test
	void productRequiresNameCategoryPriceAndActiveFlag() throws Exception {
		signIn("test-password");
		var response = write("POST", PRODUCTS, """
				{"name":"  ","category":"UNKNOWN"}
				""");
		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(json.readTree(response.body()).get("errors").propertyNames())
				.containsExactlyInAnyOrder("name", "category", "priceCents", "active");
	}

	@Test
	void fractionalCentsAreRejectedInsteadOfRoundedDown() throws Exception {
		signIn("test-password");
		var response = write("POST", PRODUCTS, WATER.replace("150", "150.5"));
		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(json.readTree(response.body()).get("errors").has("priceCents")).isTrue();
	}

	@Test
	void adminCanReadTheCatalogIncludingDisabledProducts() throws Exception {
		signIn("test-password");
		var created = write("POST", PRODUCTS, WATER.replace("true", "false"));
		assertThat(created.statusCode()).isEqualTo(201);
		JsonNode products = get(PRODUCTS);
		assertThat(products.size()).isEqualTo(1);
		assertThat(products.get(0)).isEqualTo(json.readTree(created.body()));
		assertThat(products.get(0).get("active").asBoolean()).isFalse();
	}

	@Test
	void adminCanEditAndDeactivateAProduct() throws Exception {
		signIn("test-password");
		long id = createWater();
		var response = write("PUT", PRODUCTS + "/" + id, """
				{"name":"Köfte","category":"FOOD","priceCents":550,"active":false}
				""");
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode product = get(PRODUCTS).get(0);
		assertThat(product.get("id").asLong()).isEqualTo(id);
		assertThat(product.get("name").asString()).isEqualTo("Köfte");
		assertThat(product.get("category").asString()).isEqualTo("FOOD");
		assertThat(product.get("priceCents").asInt()).isEqualTo(550);
		assertThat(product.get("active").asBoolean()).isFalse();
	}

	private long createWater() throws Exception {
		var response = write("POST", PRODUCTS, WATER);
		assertThat(response.statusCode()).isEqualTo(201);
		return json.readTree(response.body()).get("id").asLong();
	}

	@Test
	void adminCanFindTheActiveFestival() throws Exception {
		long festival = activeFestival();
		signIn("test-password");
		JsonNode events = get("/api/admin/events");
		assertThat(events.get(0).get("id").asLong()).isEqualTo(festival);
		assertThat(events.get(0).get("name").asString()).isEqualTo("Fest");
		assertThat(events.get(0).get("active").asBoolean()).isTrue();
	}

	private long activeFestival() {
		return db.queryForObject("""
				INSERT INTO event (name, start_date, end_date, active)
				VALUES ('Fest', CURRENT_DATE, CURRENT_DATE + 2, true) RETURNING id
				""", Long.class);
	}

	@Test
	void cashRegisterFollowsEventPriceAndSelectionChanges() throws Exception {
		long festival = activeFestival();
		signIn("test-password");
		long water = createWater();
		String offer = "/api/admin/events/" + festival + "/products/" + water;
		assertThat(get("/api/products").size()).isZero();

		assertThat(write("PUT", offer, """
				{"active":true,"priceOverrideCents":175}
				""").statusCode()).isEqualTo(204);
		assertThat(get("/api/products").get(0).get("priceCents").asInt()).isEqualTo(175);

		assertThat(write("PUT", offer, """
				{"active":true,"priceOverrideCents":null}
				""").statusCode()).isEqualTo(204);
		assertThat(get("/api/products").get(0).get("priceCents").asInt()).isEqualTo(150);

		assertThat(write("PUT", offer, """
				{"active":false,"priceOverrideCents":null}
				""").statusCode()).isEqualTo(204);
		assertThat(get("/api/products").size()).isZero();
	}

	@Test
	void adminCanReadTheStoredSelectionAndPriceOverride() throws Exception {
		long festival = activeFestival();
		signIn("test-password");
		long water = createWater();
		String offers = "/api/admin/events/" + festival + "/products";
		write("PUT", offers + "/" + water, """
				{"active":true,"priceOverrideCents":125}
				""");

		JsonNode stored = get(offers).get(0);
		assertThat(stored.get("productId").asLong()).isEqualTo(water);
		assertThat(stored.get("active").asBoolean()).isTrue();
		assertThat(stored.get("priceOverrideCents").asInt()).isEqualTo(125);
	}

	@Test
	void logoutEndsTheAdminSession() throws Exception {
		signIn("test-password");
		get(PRODUCTS);
		assertThat(write("POST", "/api/admin/logout", "").statusCode()).isEqualTo(204);
		assertThat(write("POST", PRODUCTS, WATER).statusCode()).isEqualTo(401);
	}

	@Test
	void wrongPasswordDoesNotGrantAdminAccess() throws Exception {
		assertThat(signIn("incorrect")).isEqualTo(401);
		assertThat(write("POST", PRODUCTS, WATER).statusCode()).isEqualTo(401);
	}

	@Test
	void evenAnAdminNeedsACsrfTokenToWrite() throws Exception {
		signIn("test-password");
		var request = request(PRODUCTS).header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(WATER)).build();
		assertThat(client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(403);
		assertThat(get(PRODUCTS).size()).isZero();
	}

	@Test
	void invalidOverrideLeavesThePreviousPriceInPlace() throws Exception {
		long festival = activeFestival();
		signIn("test-password");
		String offer = "/api/admin/events/" + festival + "/products/" + createWater();
		write("PUT", offer, """
				{"active":true,"priceOverrideCents":175}
				""");
		var rejected = write("PUT", offer, """
				{"active":true,"priceOverrideCents":-1}
				""");
		assertThat(rejected.statusCode()).isEqualTo(400);
		assertThat(json.readTree(rejected.body()).get("errors").has("priceOverrideCents")).isTrue();
		assertThat(get("/api/products").get(0).get("priceCents").asInt()).isEqualTo(175);
	}

	@Test
	void anonymousClientCannotChangeAnEventPrice() throws Exception {
		long festival = activeFestival();
		assertThat(signIn("test-password")).isEqualTo(204);
		String offer = "/api/admin/events/" + festival + "/products/" + createWater();
		write("POST", "/api/admin/logout", "");
		assertThat(write("PUT", offer, """
				{"active":true,"priceOverrideCents":1}
				""").statusCode()).isEqualTo(401);
		assertThat(get("/api/products").size()).isZero();
	}

	@Test
	void updatingAnUnknownProductDoesNotCreateIt() throws Exception {
		signIn("test-password");
		assertThat(write("PUT", PRODUCTS + "/999999", WATER).statusCode()).isEqualTo(404);
		assertThat(get(PRODUCTS).size()).isZero();
	}

	private JsonNode get(String path) throws Exception {
		var response = client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).isEqualTo(200);
		return json.readTree(response.body());
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
	}
}
