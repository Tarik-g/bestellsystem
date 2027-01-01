package com.bestellsystem;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
class OrderApiTests {
	@Container
	static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		var encoder = new BCryptPasswordEncoder(4);
		registry.add("app.admin.password-hash", () -> encoder.encode("test-password"));
		registry.add("PIN_F_HASH", () -> encoder.encode("012345"));
		registry.add("PIN_M_HASH", () -> encoder.encode("234567"));
		registry.add("PIN_GRILL_HASH", () -> encoder.encode("345678"));
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", postgres::getUsername);
		registry.add("spring.datasource.password", postgres::getPassword);
	}

	@LocalServerPort int port;
	@Autowired JdbcTemplate db;
	@Autowired ObjectMapper json;
	private long event;
	private long food;
	private long drink;
	private final HttpClient phone = HttpClient.newBuilder()
			.cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();

	@BeforeEach
	void setUpFestival() {
		db.update("UPDATE event SET active = false WHERE active");
		event = db.queryForObject("""
				INSERT INTO event (name, start_date, end_date, active)
				VALUES ('Fest', CURRENT_DATE, CURRENT_DATE, true) RETURNING id
				""", Long.class);
		food = db.queryForObject("""
				INSERT INTO product (name, category, price_cents) VALUES ('Köfte','FOOD',500) RETURNING id
				""", Long.class);
		drink = db.queryForObject("""
				INSERT INTO product (name, category, price_cents) VALUES ('Ayran','DRINK',150) RETURNING id
				""", Long.class);
		db.update("""
				INSERT INTO event_product (event_id, product_id, price_override_cents)
				VALUES (?, ?, 600), (?, ?, NULL)
				""", event, food, event, drink);
	}

	@AfterEach
	void closePhone() throws Exception {
		try (phone) {
			logout();
		}
	}

	@Test
	void receiptUsesTheSessionAndFestivalPricesEvenIfTheClientSendsDifferentValues() throws Exception {
		login("F", "012345");
		var response = order(UUID.randomUUID(), mixedCart());
		assertThat(response.statusCode()).isEqualTo(201);
		var receipt = json.readTree(response.body());
		assertThat(receipt.get("orderNumber").asString()).isEqualTo("F001");
		assertThat(receipt.get("totalCents").asLong()).isEqualTo(1350);
		assertThat(receipt.get("items").size()).isEqualTo(2);
		assertThat(receipt.get("items").get(0).get("unitPriceCents").asInt()).isEqualTo(600);
	}

	@Test
	void retryReturnsOriginalReceiptAndDoesNotUseAnotherNumber() throws Exception {
		login("F", "012345");
		UUID key = UUID.randomUUID();
		var first = order(key, mixedCart());
		assertThat(first.statusCode()).isEqualTo(201);
		db.update("UPDATE event_product SET price_override_cents = 700 WHERE event_id = ?", event);
		var retry = order(key, mixedCart());
		assertThat(json.readTree(retry.body())).isEqualTo(json.readTree(first.body()));
		assertThat(json.readTree(order(UUID.randomUUID(), mixedCart()).body()).get("orderNumber").asString())
				.isEqualTo("F002");
	}

	@Test
	void changedTotalRequiresNewConfirmationBeforeSavingThePaidOrder() throws Exception {
		login("F", "012345");
		var cart = """
				{"expectedTotalCents":600,"items":[{"productId":%d,"quantity":1}]}
				""".formatted(food);
		var key = UUID.randomUUID();
		db.update("UPDATE event_product SET price_override_cents = 700 WHERE product_id = ?", food);
		assertThat(order(key, cart).statusCode()).isEqualTo(409);
		var corrected = cart.replace(":600,", ":700,");
		var receipt = json.readTree(order(key, corrected).body());
		assertThat(receipt.get("orderNumber").asString()).isEqualTo("F001");
		assertThat(receipt.get("totalCents").asLong()).isEqualTo(700);
		db.update("UPDATE event_product SET price_override_cents = 800 WHERE product_id = ?", food);
		assertThat(json.readTree(order(key, corrected).body())).isEqualTo(receipt);
	}

	@Test
	void simultaneousOrdersGetDistinctConsecutiveNumbers() throws Exception {
		login("F", "012345");
		var csrf = json.readTree(send(request("/api/csrf")).body()).get("token").asString();
		var calls = IntStream.range(0, 6).mapToObj(index -> sendAsync(csrf, UUID.randomUUID())).toList();
		var receipts = calls.stream().map(CompletableFuture::join).toList();
		assertThat(receipts).extracting(node -> node.get("orderNumber").asString())
				.containsExactlyInAnyOrder("F001", "F002", "F003", "F004", "F005", "F006");
	}

	private CompletableFuture<JsonNode> sendAsync(String csrf, UUID key) {
		return sendOrder(phone, csrf, key, mixedCart());
	}

	private CompletableFuture<JsonNode> sendOrder(HttpClient client, String csrf, UUID key, String body) {
		var request = request("/api/orders").timeout(Duration.ofSeconds(15)).header("X-CSRF-TOKEN", csrf)
				.header("Idempotency-Key", key.toString()).header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body)).build();
		return client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
			assertThat(response.statusCode()).isEqualTo(201);
			return json.readTree(response.body());
		});
	}

	@Test
	void fiftySalesAcrossBothRegistersSurviveConcurrentRetries() throws Exception {
		login("F", "012345");
		try (var other = station("M", "234567");
				AutoCloseable logoutOther = () -> other.send(post(other, "/api/logout", "").build(),
						HttpResponse.BodyHandlers.discarding())) {
			var fToken = json.readTree(send(request("/api/csrf")).body()).get("token").asString();
			var mToken = json.readTree(other.send(request("/api/csrf").build(), HttpResponse.BodyHandlers.ofString())
					.body()).get("token").asString();
			var drinks = "{\"items\":[{\"productId\":%d,\"quantity\":1}]}".formatted(drink);
			var ids = new HashSet<Long>();
			int sequence = 0;
			// Optional one-hour run: one pair per 144 seconds, including the final observation interval.
			long interval = Boolean.getBoolean("acceptance.hour") ? Duration.ofHours(1).toNanos() / 25 : 0;
			long start = System.nanoTime();
			for (int pair = 0; pair < 25; pair++) {
				boolean drinksOnly = pair % 5 == 0;
				String cart = drinksOnly ? drinks : mixedCart();
				var fKey = UUID.randomUUID();
				var mKey = UUID.randomUUID();
				var f = sendOrder(phone, fToken, fKey, cart);
				var m = sendOrder(other, mToken, mKey, cart);
				if (pair % 5 == 1) {
					var fRetry = sendOrder(phone, fToken, fKey, cart);
					var mRetry = sendOrder(other, mToken, mKey, cart);
					assertThat(fRetry.join()).isEqualTo(f.join());
					assertThat(mRetry.join()).isEqualTo(m.join());
				}
				if (!drinksOnly) sequence++;
				checkSale(f.join(), "F", sequence, drinksOnly);
				checkSale(m.join(), "M", sequence, drinksOnly);
				ids.add(f.join().get("id").asLong());
				ids.add(m.join().get("id").asLong());
				if (interval > 0 && pair < 24) {
					TimeUnit.NANOSECONDS.sleep(interval * (pair + 1) - (System.nanoTime() - start));
				}
			}
			long elapsed = Duration.ofNanos(System.nanoTime() - start).toMillis();
			System.out.printf("50 sales, 10 retries, two registers: %d ms%n", elapsed);
			assertThat(elapsed).isLessThanOrEqualTo(Duration.ofHours(1).toMillis());
			assertThat(ids).hasSize(50);
			if (interval > 0) {
				TimeUnit.NANOSECONDS.sleep(Duration.ofHours(1).toNanos() - (System.nanoTime() - start));
			}
		}
		logout();
		login("GRILL", "345678");
		var queue = json.readTree(send(request("/api/grill/orders")).body());
		assertThat(queue.size()).isEqualTo(40);
		var quantities = json.readTree(send(request("/api/grill/quantities")).body());
		assertThat(quantities.size()).isEqualTo(1);
		assertThat(quantities.get(0).get("name").asString()).isEqualTo("Köfte");
		assertThat(quantities.get(0).get("quantity").asLong()).isEqualTo(80);
		logout();
		loginAdmin();
		var sales = json.readTree(send(request("/api/admin/events/" + event + "/sales")).body());
		assertThat(sales.get("quantity").asLong()).isEqualTo(130);
		assertThat(sales.get("totalCents").asLong()).isEqualTo(55500);
	}

	private void checkSale(JsonNode receipt, String register, int sequence, boolean drinksOnly) {
		assertThat(receipt.get("paymentStatus").asString()).isEqualTo("PAID");
		assertThat(receipt.get("status").asString()).isEqualTo(drinksOnly ? "COMPLETED" : "OPEN");
		assertThat(receipt.get("totalCents").asLong()).isEqualTo(drinksOnly ? 150 : 1350);
		if (drinksOnly) {
			assertThat(receipt.get("orderNumber").isNull()).isTrue();
		} else {
			assertThat(receipt.get("orderNumber").asString()).isEqualTo(register + "%03d".formatted(sequence));
		}
	}

	@Test
	void concurrentRetriesReturnOneOrder() throws Exception {
		login("M", "234567");
		var csrf = json.readTree(send(request("/api/csrf")).body()).get("token").asString();
		UUID key = UUID.randomUUID();
		var calls = IntStream.range(0, 5).mapToObj(index -> sendAsync(csrf, key)).toList();
		var receipts = calls.stream().map(CompletableFuture::join).toList();
		assertThat(receipts).containsOnly(receipts.getFirst());
		assertThat(receipts.getFirst().get("orderNumber").asString()).isEqualTo("M001");
		assertThat(json.readTree(order(UUID.randomUUID(), mixedCart()).body()).get("orderNumber").asString())
				.isEqualTo("M002");
	}

	@Test
	void oneKeyCannotBeReusedWithDifferentQuantities() throws Exception {
		login("F", "012345");
		UUID key = UUID.randomUUID();
		assertThat(order(key, mixedCart()).statusCode()).isEqualTo(201);
		assertThat(order(key, mixedCart().replace("\"quantity\":2", "\"quantity\":3")).statusCode())
				.isEqualTo(409);
	}

	@Test
	void oneUnavailableProductRejectsTheEntireOrderWithoutUsingANumber() throws Exception {
		login("M", "234567");
		db.update("UPDATE event_product SET active = false WHERE event_id = ? AND product_id = ?", event, drink);
		assertThat(order(UUID.randomUUID(), mixedCart()).statusCode()).isEqualTo(409);
		db.update("UPDATE event_product SET active = true WHERE event_id = ?", event);
		var receipt = json.readTree(order(UUID.randomUUID(), mixedCart()).body());
		assertThat(receipt.get("orderNumber").asString()).isEqualTo("M001");
	}

	@Test
	void orderNeedsAnActiveFestival() throws Exception {
		login("F", "012345");
		db.update("UPDATE event SET active = false WHERE id = ?", event);
		assertThat(order(UUID.randomUUID(), mixedCart()).statusCode()).isEqualTo(409);
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "{\"items\":[]}", "{\"items\":[null]}",
			"{\"items\":[{\"quantity\":1}]}", "{\"items\":[{\"productId\":1,\"quantity\":0}]}",
			"{\"items\":[{\"productId\":1,\"quantity\":-2}]}", "{\"items\":[{\"productId\":1,\"quantity\":1.5}]}"})
	void invalidCartsAreRejected(String body) throws Exception {
		login("F", "012345");
		assertThat(order(UUID.randomUUID(), body).statusCode()).isEqualTo(400);
	}

	@Test
	void onlyRegistersCanPlaceOrders() throws Exception {
		assertThat(order(UUID.randomUUID(), mixedCart()).statusCode()).isEqualTo(401);
		login("GRILL", "345678");
		assertThat(order(UUID.randomUUID(), mixedCart()).statusCode()).isEqualTo(403);
	}

	@Test
	void ordersArePaidAtCreationAndOnlyDrinksAreCompletedImmediately() throws Exception {
		login("F", "012345");
		String drinks = "{\"items\":[{\"productId\":%d,\"quantity\":1}]}".formatted(drink);
		JsonNode paid = json.readTree(order(UUID.randomUUID(), drinks).body());
		assertThat(paid.get("paymentStatus").asString()).isEqualTo("PAID");
		assertThat(paid.get("status").asString()).isEqualTo("COMPLETED");
		JsonNode mixed = json.readTree(order(UUID.randomUUID(), mixedCart()).body());
		assertThat(mixed.get("status").asString()).isEqualTo("OPEN");
		assertThat(mixed.get("paymentStatus").asString()).isEqualTo("PAID");
	}

	@Test
	void drinksBetweenFoodOrdersDoNotConsumePickupNumbers() throws Exception {
		login("F", "012345");
		String meal = "{\"items\":[{\"productId\":%d,\"quantity\":1}]}".formatted(food);
		String drinks = "{\"items\":[{\"productId\":%d,\"quantity\":2}]}".formatted(drink);
		var first = json.readTree(order(UUID.randomUUID(), meal).body());
		UUID key = UUID.randomUUID();
		var firstDrink = json.readTree(order(key, drinks).body());
		var secondDrink = json.readTree(order(UUID.randomUUID(), drinks).body());
		var next = json.readTree(order(UUID.randomUUID(), mixedCart()).body());

		assertThat(first.get("orderNumber").asString()).isEqualTo("F001");
		assertThat(next.get("orderNumber").asString()).isEqualTo("F002");
		assertThat(firstDrink.get("orderNumber").isNull()).isTrue();
		assertThat(secondDrink.get("orderNumber").isNull()).isTrue();
		assertThat(secondDrink.get("id")).isNotEqualTo(firstDrink.get("id"));
		assertThat(json.readTree(order(key, drinks).body())).isEqualTo(firstDrink);
	}

	@Test
	void grillReceivesOnlyOpenFoodInOrderFromBothRegisters() throws Exception {
		login("F", "012345");
		assertThat(send(request("/api/grill/orders")).statusCode()).isEqualTo(403);
		order(UUID.randomUUID(), "{\"items\":[{\"productId\":%d,\"quantity\":1}]}".formatted(drink));
		assertThat(order(UUID.randomUUID(), mixedCart()).statusCode()).isEqualTo(201);
		logout();
		login("M", "234567");
		assertThat(order(UUID.randomUUID(), mixedCart()).statusCode()).isEqualTo(201);
		logout();
		login("GRILL", "345678");

		var response = send(request("/api/grill/orders"));
		assertThat(response.statusCode()).isEqualTo(200);
		var queue = json.readTree(response.body());
		assertThat(queue.size()).isEqualTo(2);
		assertThat(queue.get(0).get("orderNumber").asString()).isEqualTo("F001");
		assertThat(queue.get(1).get("orderNumber").asString()).isEqualTo("M001");
		for (JsonNode order : queue) {
			var positions = order.get("items");
			assertThat(positions.size()).isEqualTo(1);
			assertThat(positions.get(0).get("name").asString()).isEqualTo("Köfte");
			assertThat(positions.get(0).get("quantity").asInt()).isEqualTo(2);
			assertThat(positions.get(0).has("unitPriceCents")).isFalse();
		}
	}

	@Test
	void retryCannotChangePaymentStatus() throws Exception {
		login("F", "012345");
		UUID key = UUID.randomUUID();
		var first = order(key, mixedCart());
		assertThat(first.statusCode()).isEqualTo(201);
		String retry = json.readTree(mixedCart()).asObject().put("paymentStatus", "UNPAID").toString();
		assertThat(json.readTree(first.body()).get("paymentStatus").asString()).isEqualTo("PAID");
		assertThat(json.readTree(order(key, retry).body())).isEqualTo(json.readTree(first.body()));
	}

	@Test
	void aNewFestivalStartsFreshAndHidesEarlierOrdersFromTheGrill() throws Exception {
		login("F", "012345");
		UUID key = UUID.randomUUID();
		var first = json.readTree(order(key, mixedCart()).body());
		setUpFestival();
		var next = json.readTree(order(key, mixedCart()).body());
		assertThat(next.get("orderNumber").asString()).isEqualTo("F001");
		assertThat(next.get("id")).isNotEqualTo(first.get("id"));
		logout();
		login("GRILL", "345678");
		var queue = json.readTree(send(request("/api/grill/orders")).body());
		assertThat(queue.size()).isEqualTo(1);
		assertThat(queue.get(0).get("id")).isEqualTo(next.get("id"));
	}

	@Test
	void keyIsRequiredAndSubmittedOrderHasNoEditOrDeleteRoute() throws Exception {
		login("F", "012345");
		assertThat(send(post("/api/orders", mixedCart()).header("Content-Type", "application/json"))
				.statusCode()).isEqualTo(400);
		UUID key = UUID.randomUUID();
		var receipt = json.readTree(order(key, mixedCart()).body());
		String path = "/api/orders/" + receipt.get("id").asLong();
		for (String method : new String[] {"PUT", "PATCH", "DELETE"}) {
			var attempt = post(path, "").header("Content-Type", "application/json")
					.method(method, HttpRequest.BodyPublishers.ofString(mixedCart()));
			assertThat(send(attempt).statusCode()).isIn(403, 404, 405);
		}
		assertThat(json.readTree(order(key, mixedCart()).body())).isEqualTo(receipt);
	}

	@Test
	void anUnrepresentableTotalIsRejectedWithoutSavingAnOrder() throws Exception {
		login("F", "012345");
		db.update("UPDATE event_product SET price_override_cents = ? WHERE event_id = ?", Integer.MAX_VALUE, event);
		String line = "{\"productId\":%d,\"quantity\":2147483647}".formatted(food);
		String cart = "{\"items\":[%s,%s,%s]}".formatted(line, line, line);
		try (var live = new Live(phone)) {
			live.next();
			assertThat(order(UUID.randomUUID(), cart).statusCode()).isEqualTo(400);
			var receipt = json.readTree(order(UUID.randomUUID(), mixedCart()).body());
			assertThat(receipt.get("orderNumber").asString()).isEqualTo("F001");
			assertThat(live.next().get("orderId")).isEqualTo(receipt.get("id"));
		}
	}

	@Test
	void aRegisterCannotCreateAnUnpaidFoodOrder() throws Exception {
		login("F", "012345");
		String cart = """
				{"items":[{"productId":%d,"quantity":1}],"paymentStatus":"UNPAID"}
				""".formatted(food);
		var receipt = json.readTree(order(UUID.randomUUID(), cart).body());
		assertThat(receipt.get("paymentStatus").asString()).isEqualTo("PAID");
		assertThat(receipt.get("status").asString()).isEqualTo("OPEN");
	}

	@Test
	void grillFinishesOpenOrderInOneStep() throws Exception {
		login("F", "012345");
		UUID key = UUID.randomUUID();
		long id = json.readTree(order(key, mixedCart()).body()).get("id").asLong();
		logout();
		login("GRILL", "345678");
		complete(phone, id);
		assertThat(json.readTree(send(request("/api/grill/orders")).body()).size()).isZero();
		logout();
		login("F", "012345");
		var receipt = json.readTree(order(key, mixedCart()).body());
		assertThat(receipt.get("status").asString()).isEqualTo("COMPLETED");
		assertThat(receipt.get("paymentStatus").asString()).isEqualTo("PAID");
	}

	@Test
	void onlyWomenRegisterSeesItsFinishedMealNumbersUntilAcknowledged() throws Exception {
		String notices = "/api/orders/finished";
		login("F", "012345");
		long first = placeMixedOrder();
		long second = placeMixedOrder();
		String drinks = "{\"items\":[{\"productId\":%d,\"quantity\":1}]}".formatted(drink);
		assertThat(order(UUID.randomUUID(), drinks).statusCode()).isEqualTo(201);
		String seen = notices + "/" + first + "/seen";
		logout();
		login("M", "234567");
		long other = placeMixedOrder();
		assertThat(send(request(notices)).statusCode()).isEqualTo(403);
		logout();
		login("GRILL", "345678");
		complete(phone, first);
		complete(phone, other);
		complete(phone, second);
		assertThat(send(post(seen, "")).statusCode()).isEqualTo(403);
		logout();
		login("F", "012345");
		var response = send(request(notices));
		assertThat(response.statusCode()).isEqualTo(200);
		var list = json.readTree(response.body());
		assertThat(list.size()).isEqualTo(2);
		assertThat(list.get(0).get("orderNumber").asString()).isEqualTo("F001");
		assertThat(list.get(1).get("orderNumber").asString()).isEqualTo("F002");
		assertThat(send(post(seen, "")).statusCode()).isEqualTo(204);
		var remaining = json.readTree(send(request(notices)).body());
		assertThat(remaining.size()).isEqualTo(1);
		assertThat(remaining.get(0).get("id").asLong()).isEqualTo(second);
		setUpFestival();
		assertThat(json.readTree(send(request(notices)).body()).size()).isZero();
	}

	@Test
	void onlyTheGrillCanConfirmHandover() throws Exception {
		login("F", "012345");
		long id = placeMixedOrder();
		String path = "/api/grill/orders/" + id + "/complete";
		assertProblem(send(post(path, "")), 403, "Rolle");
		logout();
		loginAdmin();
		assertProblem(send(post(path, "")), 403, "Rolle");
		logout();
		login("GRILL", "345678");
		assertThat(send(post(path, "")).statusCode()).isEqualTo(204);
		assertProblem(send(post(path, "")), 409, "bereits abgeschlossen");
	}

	private void assertProblem(HttpResponse<String> response, int status, String reason) {
		assertThat(response.statusCode()).isEqualTo(status);
		assertThat(json.readTree(response.body()).path("detail").asString()).contains(reason);
	}

	@Test
	void simultaneousHandoverRequestsCompleteTheOrderOnlyOnce() throws Exception {
		login("M", "234567");
		long id = placeMixedOrder();
		logout();
		login("GRILL", "345678");
		var complete = post("/api/grill/orders/" + id + "/complete", "").build();
		var first = phone.sendAsync(complete, HttpResponse.BodyHandlers.discarding());
		var second = phone.sendAsync(complete, HttpResponse.BodyHandlers.discarding());
		assertThat(new int[] {first.join().statusCode(), second.join().statusCode()}).containsExactlyInAnyOrder(204, 409);
		assertThat(json.readTree(send(request("/api/grill/orders")).body()).size()).isZero();
	}

	@Test
	void grillTotalsIncludeOnlyOutstandingFoodFromBothRegisters() throws Exception {
		login("F", "012345");
		String path = "/api/grill/quantities";
		assertThat(send(request(path)).statusCode()).isEqualTo(403);
		long completed = placeMixedOrder();
		placeMixedOrder();
		logout();
		login("M", "234567");
		placeMixedOrder();
		logout();
		login("GRILL", "345678");
		complete(phone, completed);
		var response = send(request(path));
		assertThat(response.statusCode()).isEqualTo(200);
		var quantities = json.readTree(response.body());
		assertThat(quantities.size()).isEqualTo(1);
		assertThat(quantities.get(0).get("name").asString()).isEqualTo("Köfte");
		assertThat(quantities.get(0).get("quantity").asLong()).isEqualTo(4);
	}

	private long placeMixedOrder() throws Exception {
		var response = order(UUID.randomUUID(), mixedCart());
		assertThat(response.statusCode()).isEqualTo(201);
		return json.readTree(response.body()).get("id").asLong();
	}

	@Test
	void eventSalesCountOpenAndCompletedOrdersAtTheirOriginalPrices() throws Exception {
		login("F", "012345");
		String path = "/api/admin/events/" + event + "/sales";
		assertThat(send(request(path)).statusCode()).isEqualTo(403);
		long completed = placeMixedOrder();
		logout();
		login("GRILL", "345678");
		complete(phone, completed);
		logout();
		login("M", "234567");
		placeMixedOrder();
		String drinks = "{\"items\":[{\"productId\":%d,\"quantity\":1}]}".formatted(drink);
		assertThat(order(UUID.randomUUID(), drinks).statusCode()).isEqualTo(201);
		db.update("UPDATE event_product SET price_override_cents = 999 WHERE event_id = ?", event);
		setUpFestival();
		placeMixedOrder();
		logout();
		loginAdmin();

		var response = send(request(path));
		assertThat(response.statusCode()).isEqualTo(200);
		var sales = json.readTree(response.body());
		assertThat(sales.get("totalCents").asLong()).isEqualTo(2850);
		assertThat(sales.get("quantity").asLong()).isEqualTo(7);
		var products = sales.get("products");
		assertThat(products.size()).isEqualTo(2);
		assertThat(products.get(0).get("name").asString()).isEqualTo("Ayran");
		assertThat(products.get(0).get("quantity").asLong()).isEqualTo(3);
		assertThat(products.get(0).get("totalCents").asLong()).isEqualTo(450);
		assertThat(products.get(1).get("name").asString()).isEqualTo("Köfte");
		assertThat(products.get(1).get("quantity").asLong()).isEqualTo(4);
		assertThat(products.get(1).get("totalCents").asLong()).isEqualTo(2400);
	}

	private void loginAdmin() throws Exception {
		var login = post("/api/admin/login", "username=admin&password=test-password")
				.header("Content-Type", "application/x-www-form-urlencoded");
		assertThat(send(login).statusCode()).isEqualTo(204);
	}

	@Test
	void oldOrdersCannotBeHandedOverAtTheNextFestival() throws Exception {
		login("F", "012345");
		long previous = placeMixedOrder();
		setUpFestival();
		logout();
		login("GRILL", "345678");
		assertProblem(send(post("/api/grill/orders/" + previous + "/complete", "")), 404, "nicht gefunden");
		assertProblem(send(post("/api/grill/orders/0/complete", "")), 404, "nicht gefunden");
		assertThat(json.readTree(send(request("/api/grill/quantities")).body()).size()).isZero();
	}

	@Test
	void aFestivalWithoutOrdersHasZeroSales() throws Exception {
		loginAdmin();
		var sales = json.readTree(send(request("/api/admin/events/" + event + "/sales")).body());
		assertThat(sales.get("totalCents").asLong()).isZero();
		assertThat(sales.get("quantity").asLong()).isZero();
		assertThat(sales.get("products").size()).isZero();
	}

	@Test
	void registerSnapshotContainsOnlyItsOwnOpenOrdersForTheActiveEvent() throws Exception {
		login("F", "012345");
		placeMixedOrder();
		setUpFestival();
		long completed = placeMixedOrder();
		long open = placeMixedOrder();
		logout();
		login("M", "234567");
		placeMixedOrder();
		logout();
		login("GRILL", "345678");
		assertThat(send(request("/api/orders")).statusCode()).isEqualTo(403);
		complete(phone, completed);
		logout();
		login("F", "012345");
		var response = send(request("/api/orders?register=M"));
		assertThat(response.statusCode()).isEqualTo(200);
		var queue = json.readTree(response.body());
		assertThat(queue.size()).isEqualTo(1);
		assertThat(queue.get(0).get("id").asLong()).isEqualTo(open);
		assertThat(queue.get(0).get("orderNumber").asString()).isEqualTo("F002");
		assertThat(queue.get(0).get("items").size()).isEqualTo(2);
	}

	@Test
	void onlySignedInStationsCanSubscribe() throws Exception {
		assertHandshakeDenied(401);
		loginAdmin();
		assertHandshakeDenied(403);
		logout();
		login("F", "012345");
		try (var live = new Live(phone)) {
			assertThat(live.next().get("type").asString()).isEqualTo("READY");
		}
	}

	private void assertHandshakeDenied(int status) throws Exception {
		try (var ignored = new Live(phone)) {
			throw new AssertionError("Unexpected WebSocket connection");
		} catch (java.util.concurrent.ExecutionException error) {
			assertThat(error.getCause()).isInstanceOfSatisfying(WebSocketHandshakeException.class,
					failure -> assertThat(failure.getResponse().statusCode()).isEqualTo(status));
		}
	}

	private class Live implements WebSocket.Listener, AutoCloseable {
		private final CompletableFuture<Integer> closed = new CompletableFuture<>();
		private final LinkedBlockingQueue<String> messages = new LinkedBlockingQueue<>();
		private final WebSocket socket;

		Live(HttpClient client) throws Exception {
			socket = client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(5))
					.buildAsync(URI.create("ws://127.0.0.1:" + port + "/api/orders/live"), this)
					.get(6, TimeUnit.SECONDS);
		}

		@Override
		public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
			messages.add(data.toString());
			ws.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
			closed.complete(statusCode);
			return null;
		}

		JsonNode next() throws Exception {
			String message = messages.poll(4, TimeUnit.SECONDS);
			assertThat(message).as("WebSocket event").isNotNull();
			return json.readTree(message);
		}

		@Override
		public void close() {
			socket.abort();
		}
	}

	@Test
	void onlyNewOpenOrdersNotifyTheRegisterAfterCommit() throws Exception {
		login("F", "012345");
		try (var live = new Live(phone)) {
			assertThat(live.next().get("type").asString()).isEqualTo("READY");
			String drinks = "{\"items\":[{\"productId\":%d,\"quantity\":1}]}".formatted(drink);
			assertThat(order(UUID.randomUUID(), drinks).statusCode()).isEqualTo(201);
			UUID key = UUID.randomUUID();
			long id = json.readTree(order(key, mixedCart()).body()).get("id").asLong();
			var created = live.next();
			assertThat(created.get("type").asString()).isEqualTo("ORDER_CREATED");
			assertThat(created.get("orderId").asLong()).isEqualTo(id);
			assertThat(created.has("items")).isFalse();
			assertThat(json.readTree(send(request("/api/orders")).body()).get(0).get("id").asLong()).isEqualTo(id);
			assertThat(order(key, mixedCart()).statusCode()).isEqualTo(201);
			long other = placeMixedOrder();
			assertThat(live.next().get("orderId").asLong()).isEqualTo(other);
		}
	}

	@Test
	void grillSeesBothRegistersAndEachRegisterOnlyItsOwnChanges() throws Exception {
		login("F", "012345");
		try (var tablet = station("GRILL", "345678"); var other = station("M", "234567");
				AutoCloseable logoutOther = () -> other.send(post(other, "/api/logout", "").build(),
						HttpResponse.BodyHandlers.discarding());
				var f = new Live(phone); var m = new Live(other); var grill = new Live(tablet)) {
			for (var client : new Live[] {f, m, grill}) {
				assertThat(client.next().get("type").asString()).isEqualTo("READY");
			}
			long id = placeMixedOrder();
			var created = f.next();
			assertThat(grill.next()).isEqualTo(created);
			complete(tablet, id);
			var completed = grill.next();
			assertThat(completed.get("type").asString()).isEqualTo("ORDER_COMPLETED");
			assertThat(completed.get("orderId").asLong()).isEqualTo(id);
			assertThat(f.next()).isEqualTo(completed);
			assertThat(json.readTree(send(request("/api/orders")).body()).size()).isZero();

			var cart = post(other, "/api/orders", mixedCart()).header("Idempotency-Key", UUID.randomUUID().toString())
					.header("Content-Type", "application/json").build();
			var receipt = other.send(cart, HttpResponse.BodyHandlers.ofString());
			long otherId = json.readTree(receipt.body()).get("id").asLong();
			assertThat(m.next().get("orderId").asLong()).isEqualTo(otherId);
			assertThat(grill.next().get("orderId").asLong()).isEqualTo(otherId);
			complete(tablet, otherId);
			assertThat(m.next().get("type").asString()).isEqualTo("ORDER_COMPLETED");
			long next = placeMixedOrder();
			assertThat(f.next().get("orderId").asLong()).isEqualTo(next);
		}
	}

	private void complete(HttpClient tablet, long id) throws Exception {
		var handover = post(tablet, "/api/grill/orders/" + id + "/complete", "").build();
		assertThat(tablet.send(handover, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(204);
	}

	private HttpClient station(String role, String pin) throws Exception {
		var client = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
		var login = post(client, "/api/pin/login", "role=" + role + "&pin=" + pin)
				.header("Content-Type", "application/x-www-form-urlencoded").build();
		assertThat(client.send(login, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(204);
		return client;
	}

	@Test
	void logoutEndsEverySubscriptionForThisSession() throws Exception {
		login("F", "012345");
		try (var live = new Live(phone); var secondTab = new Live(phone)) {
			live.next();
			secondTab.next();
			logout();
			assertThat(live.closed.get(3, TimeUnit.SECONDS)).isEqualTo(1008);
			assertThat(secondTab.closed.get(3, TimeUnit.SECONDS)).isEqualTo(1008);
		}
	}

	@Test
	void stationCanCheckWhetherTheConnectionIsAlive() throws Exception {
		login("GRILL", "345678");
		try (var live = new Live(phone)) {
			live.next();
			live.socket.sendText("PING", true).join();
			assertThat(live.next().get("type").asString()).isEqualTo("PONG");
		}
	}

	private String mixedCart() {
		return """
				{"register":"M","totalCents":1,"items":[
				  {"productId":%d,"quantity":2,"unitPriceCents":1},
				  {"productId":%d,"quantity":1}
				]}
				""".formatted(food, drink);
	}

	private void login(String role, String pin) throws Exception {
		var login = post("/api/pin/login", "role=" + role + "&pin=" + pin)
				.header("Content-Type", "application/x-www-form-urlencoded");
		assertThat(send(login).statusCode()).isEqualTo(204);
	}

	private void logout() throws Exception {
		assertThat(send(post("/api/logout", "")).statusCode()).isEqualTo(204);
	}

	private HttpResponse<String> order(UUID key, String body) throws Exception {
		return send(post("/api/orders", body).header("Idempotency-Key", key.toString())
				.header("Content-Type", "application/json"));
	}

	private HttpRequest.Builder post(String path, String body) throws Exception {
		return post(phone, path, body);
	}

	private HttpRequest.Builder post(HttpClient client, String path, String body) throws Exception {
		var response = client.send(request("/api/csrf").build(), HttpResponse.BodyHandlers.ofString());
		JsonNode csrf = json.readTree(response.body());
		return request(path).header("X-CSRF-TOKEN", csrf.get("token").asString())
				.POST(HttpRequest.BodyPublishers.ofString(body));
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
	}

	private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
		return phone.send(request.build(), HttpResponse.BodyHandlers.ofString());
	}
}
