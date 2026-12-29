package com.bestellsystem;

import java.sql.SQLException;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
@SpringBootTest
@ActiveProfiles("postgres")
@Transactional
class DatabaseTests {
	private static final String NOT_NULL = "23502";
	private static final String FOREIGN_KEY = "23503";
	private static final String UNIQUE = "23505";
	private static final String CHECK = "23514";
	private static final String HISTORY_PROTECTED = "23000";

	private static final String INSERT_ITEM = """
			INSERT INTO order_item (event_id, order_id, product_id, product_name, category, unit_price_cents, quantity)
			VALUES (?, ?, ?, 'Wasser', 'DRINK', ?, ?)
			""";

	@Container
	static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", postgres::getUsername);
		registry.add("spring.datasource.password", postgres::getPassword);
	}

	@Autowired JdbcTemplate db;
	@Autowired Flyway flyway;

	@Test
	void migratedDatabaseAcceptsAnEvent() {
		event("Sommerfest");
		assertThat(db.queryForObject("SELECT name FROM event", String.class)).isEqualTo("Sommerfest");
	}

	@Test
	void oneFestivalCanSpanFridayThroughSunday() {
		db.update("""
				INSERT INTO event (name, start_date, end_date) VALUES ('Fest', '2027-06-18', '2027-06-20')
				""");
		assertThat(db.queryForObject("SELECT end_date - start_date + 1 FROM event", Integer.class)).isEqualTo(3);
	}

	@Test
	void festivalCannotEndBeforeItStarts() {
		rejects(CHECK, "INSERT INTO event (name, start_date, end_date) VALUES ('Fest', '2027-06-20', '2027-06-18')");
	}

	@Test
	void onlyOneEventCanBeActive() {
		db.update("UPDATE event SET active = true WHERE id = ?", event("A"));
		rejects(UNIQUE, "UPDATE event SET active = true WHERE id = ?", event("B"));
	}

	@Test
	void eventsShareACatalogButSelectTheirOwnProducts() {
		long summer = event("Sommerfest");
		long winter = event("Winterfest");
		long water = product("Wasser", "DRINK", 150);
		long kebab = product("Döner", "FOOD", 600);
		offer(summer, water);
		offer(winter, water);
		offer(winter, kebab);

		String menu = "SELECT name FROM event_menu WHERE event_id = ?";
		assertThat(db.queryForList(menu, String.class, summer)).containsExactly("Wasser");
		assertThat(db.queryForList(menu, String.class, winter)).containsExactlyInAnyOrder("Wasser", "Döner");
	}

	@Test
	void menuExcludesDisabledProductsAndOffers() {
		long festival = event("Fest");
		long food = product("Köfte", "FOOD", 500);
		long water = product("Wasser", "DRINK", 150);
		offer(festival, food);
		offer(festival, water);
		db.update("UPDATE product SET active = false WHERE id = ?", food);
		db.update("UPDATE event_product SET active = false WHERE product_id = ?", water);

		assertThat(db.queryForList("SELECT name FROM event_menu WHERE event_id = ?", String.class, festival))
				.isEmpty();
	}

	@Test
	void eventPriceOverridesOnlyItsOwnMenuAndCanBeReset() {
		long summer = event("Sommerfest");
		long winter = event("Winterfest");
		long food = product("Köfte", "FOOD", 500);
		offer(summer, food);
		offer(winter, food);

		db.update("UPDATE event_product SET price_override_cents = 600 WHERE event_id = ?", winter);
		String price = "SELECT price_cents FROM event_menu WHERE event_id = ? AND product_id = ?";
		assertThat(db.queryForObject(price, Integer.class, summer, food)).isEqualTo(500);
		assertThat(db.queryForObject(price, Integer.class, winter, food)).isEqualTo(600);

		db.update("UPDATE product SET price_cents = 550 WHERE id = ?", food);
		assertThat(db.queryForObject(price, Integer.class, summer, food)).isEqualTo(550);
		assertThat(db.queryForObject(price, Integer.class, winter, food)).isEqualTo(600);
		db.update("UPDATE event_product SET price_override_cents = NULL WHERE event_id = ?", winter);
		assertThat(db.queryForObject(price, Integer.class, winter, food)).isEqualTo(550);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, -1})
	void productsMustCostAtLeastOneCent(int price) {
		rejects(CHECK, "INSERT INTO product (name, category, price_cents) VALUES ('Wasser', 'DRINK', ?)", price);
	}

	@ParameterizedTest
	@ValueSource(ints = {0, -1})
	void eventPriceMustBePositive(int price) {
		long festival = event("Fest");
		offer(festival, product("Köfte", "FOOD", 500));
		rejects(CHECK, "UPDATE event_product SET price_override_cents = ? WHERE event_id = ?", price, festival);
	}

	@Test
	void productCategoryMustBeFoodOrDrink() {
		rejects(CHECK, "INSERT INTO product (name, category, price_cents) VALUES ('Tasse', 'OTHER', 100)");
	}

	@Test
	void orderStartsOpenAndUnpaid() {
		long order = order(event("Sommerfest"), "F", 1);
		assertThat(db.queryForMap("SELECT status, payment_status FROM orders WHERE id = ?", order))
				.containsEntry("status", "OPEN").containsEntry("payment_status", "UNPAID");
	}

	@Test
	void eachRegisterRestartsItsNumbersForEachEvent() {
		long summer = event("Sommerfest");
		order(summer, "F", 1);
		order(summer, "M", 1);
		order(event("Winterfest"), "F", 1);
		rejects(UNIQUE, "INSERT INTO orders (event_id, register, order_number) VALUES (?, 'F', 1)", summer);
	}

	@Test
	void unknownRegisterIsRejected() {
		rejects(CHECK, "INSERT INTO orders (event_id, register, order_number) VALUES (?, 'X', 1)", event("Fest"));
	}

	@Test
	void orderNumbersStartAtOne() {
		rejects(CHECK, "INSERT INTO orders (event_id, register, order_number) VALUES (?, 'F', 0)", event("Fest"));
	}

	@Test
	void unknownOrderStatusIsRejected() {
		rejects(CHECK, "UPDATE orders SET status = 'READY' WHERE id = ?", order(event("Fest"), "M", 1));
	}

	@Test
	void unknownPaymentStatusIsRejected() {
		rejects(CHECK, "UPDATE orders SET payment_status = 'OPEN' WHERE id = ?", order(event("Fest"), "M", 1));
	}

	@Test
	void catalogChangesDoNotRewriteAnOrder() {
		long festival = event("Fest");
		long food = product("Köfte", "FOOD", 500);
		offer(festival, food);
		db.update("UPDATE event_product SET price_override_cents = 600 WHERE event_id = ?", festival);
		long order = order(festival, "F", 1);
		db.update("""
				INSERT INTO order_item (event_id, order_id, product_id, product_name, category, unit_price_cents, quantity)
				SELECT event_id, ?, product_id, name, category, price_cents, 2
				FROM event_menu WHERE event_id = ? AND product_id = ?
				""", order, festival, food);

		db.update("UPDATE product SET name = 'Cola', category = 'DRINK', price_cents = 250 WHERE id = ?", food);
		db.update("UPDATE event_product SET price_override_cents = NULL, active = false WHERE event_id = ?", festival);

		assertThat(db.queryForMap("SELECT * FROM order_item WHERE order_id = ?", order))
				.containsEntry("product_name", "Köfte").containsEntry("category", "FOOD")
				.containsEntry("unit_price_cents", 600).containsEntry("quantity", 2);
	}

	@Test
	void productMustBeListedForTheEvent() {
		long festival = event("Fest");
		long water = product("Wasser", "DRINK", 150);
		offer(event("Anderes Fest"), water);
		rejects(FOREIGN_KEY, INSERT_ITEM, festival, order(festival, "M", 1), water, 150, 1);
	}

	@Test
	void orderMustBelongToTheSameEventAsItsItems() {
		long festival = event("Fest");
		long water = product("Wasser", "DRINK", 150);
		offer(festival, water);
		long differentOrder = order(event("Anderes Fest"), "M", 1);
		rejects(FOREIGN_KEY, INSERT_ITEM, festival, differentOrder, water, 150, 1);
	}

	@Test
	void anItemRequiresPositiveQuantity() {
		long festival = event("Fest");
		long water = product("Wasser", "DRINK", 150);
		offer(festival, water);
		rejects(CHECK, INSERT_ITEM, festival, order(festival, "F", 1), water, 150, 0);
	}

	@Test
	void anItemRequiresAPositivePrice() {
		long festival = event("Fest");
		long water = product("Wasser", "DRINK", 150);
		offer(festival, water);
		rejects(CHECK, INSERT_ITEM, festival, order(festival, "F", 1), water, 0, 1);
	}

	@Test
	void itemCategoryMustBeFoodOrDrink() {
		long order = waterOrder(1);
		rejects(CHECK, "UPDATE order_item SET category = 'OTHER' WHERE order_id = ?", order);
	}

	@Test
	void cancellationPreservesTheOrderAndItsItems() {
		long order = waterOrder(2);

		db.update("UPDATE orders SET status = 'CANCELLED', cancelled_at = CURRENT_TIMESTAMP WHERE id = ?", order);

		assertThat(db.queryForObject("""
				SELECT i.quantity FROM orders o JOIN order_item i ON i.order_id = o.id
				WHERE o.id = ? AND o.status = 'CANCELLED' AND o.cancelled_at IS NOT NULL
				""", Integer.class, order)).isEqualTo(2);
	}

	@Test
	void paidDrinksCanBeCompletedAtCheckout() {
		long order = waterOrder(1);

		db.update("""
				UPDATE orders SET payment_status = 'PAID', status = 'COMPLETED', completed_at = CURRENT_TIMESTAMP
				WHERE id = ?
				""", order);

		assertThat(db.queryForObject("""
				SELECT completed_at IS NOT NULL FROM orders
				WHERE id = ? AND payment_status = 'PAID' AND status = 'COMPLETED'
				""", Boolean.class, order)).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = {"COMPLETED", "CANCELLED"})
	void grillOnlySeesFoodFromOpenOrders(String finalStatus) {
		long festival = event("Fest");
		long water = product("Wasser", "DRINK", 150);
		long food = product("Köfte", "FOOD", 500);
		offer(festival, water);
		offer(festival, food);
		long mixed = order(festival, "F", 1);
		long drinksOnly = order(festival, "M", 1);
		db.update(INSERT_ITEM, festival, mixed, water, 150, 1);
		db.update(INSERT_ITEM, festival, drinksOnly, water, 150, 1);
		db.update("""
				INSERT INTO order_item (event_id, order_id, product_id, product_name, category, unit_price_cents, quantity)
				VALUES (?, ?, ?, 'Köfte', 'FOOD', 500, 2)
				""", festival, mixed, food);
		db.update("UPDATE orders SET payment_status = 'PAID' WHERE id = ?", mixed);

		String grill = "SELECT product_name FROM open_grill_items WHERE event_id = ?";
		assertThat(db.queryForList(grill, String.class, festival)).containsExactly("Köfte");

		db.update("UPDATE orders SET status = ? WHERE id = ?", finalStatus, mixed);
		assertThat(db.queryForList(grill, String.class, festival)).isEmpty();
	}

	@Test
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	void upgradeKeepsExistingSingleDayEventsAndTheirCatalogPrices() {
		// Isolate the older schema and commit its data before Flyway opens a new connection.
		Flyway.configure().dataSource(db.getDataSource()).schemas("upgrade_test").target("1").load().migrate();
		db.update("INSERT INTO upgrade_test.event (name, event_date) VALUES ('Fest', '2027-06-18')");
		db.update("INSERT INTO upgrade_test.product (name, category, price_cents) VALUES ('Wasser', 'DRINK', 150)");
		db.update("""
				INSERT INTO upgrade_test.event_product (event_id, product_id)
				SELECT e.id, p.id FROM upgrade_test.event e CROSS JOIN upgrade_test.product p
				""");

		Flyway.configure().dataSource(db.getDataSource()).schemas("upgrade_test").load().migrate();

		assertThat(db.queryForObject("""
				SELECT m.price_cents FROM upgrade_test.event e JOIN upgrade_test.event_menu m ON e.id = m.event_id
				WHERE e.start_date = '2027-06-18' AND e.end_date = '2027-06-18' AND m.name = 'Wasser'
				""", Integer.class)).isEqualTo(150);
	}

	@Test
	void migratingAgainPreservesExistingEvents() {
		long festival = event("Winterfest");
		assertThat(flyway.migrate().migrationsExecuted).isZero();
		assertThat(db.queryForObject("SELECT name FROM event WHERE id = ?", String.class, festival))
				.isEqualTo("Winterfest");
	}

	@Test
	void paymentStatusIsRequired() {
		rejects(NOT_NULL, "UPDATE orders SET payment_status = NULL WHERE id = ?", order(event("Fest"), "F", 1));
	}

	@Test
	void cancellingDoesNotFreeAnOrderNumber() {
		long festival = event("Fest");
		long order = order(festival, "M", 1);
		db.update("UPDATE orders SET status = 'CANCELLED', cancelled_at = CURRENT_TIMESTAMP WHERE id = ?", order);
		rejects(UNIQUE, "INSERT INTO orders (event_id, register, order_number) VALUES (?, 'M', 1)", festival);
	}

	@Test
	void evenOrdersWithoutItemsCannotBeDeleted() {
		long order = order(event("Fest"), "F", 1);
		rejects(HISTORY_PROTECTED, "DELETE FROM orders WHERE id = ?", order);
	}

	@Test
	void orderItemsCannotBeDeletedSeparately() {
		long order = waterOrder(2);
		rejects(HISTORY_PROTECTED, "DELETE FROM order_item WHERE order_id = ?", order);
	}

	@Test
	void orderHistoryCannotBeTruncated() {
		waterOrder(1);
		rejects(HISTORY_PROTECTED, "TRUNCATE orders CASCADE");
	}

	@Test
	void orderItemsCannotBeTruncated() {
		waterOrder(1);
		rejects(HISTORY_PROTECTED, "TRUNCATE order_item");
	}

	@Test
	void cancelledOrdersWithItemsCannotBeDeleted() {
		long order = waterOrder(1);
		db.update("UPDATE orders SET status = 'CANCELLED', cancelled_at = CURRENT_TIMESTAMP WHERE id = ?", order);
		rejects(HISTORY_PROTECTED, "DELETE FROM orders WHERE id = ?", order);
	}

	private long event(String name) {
		return db.queryForObject("""
				INSERT INTO event (name, start_date, end_date) VALUES (?, CURRENT_DATE, CURRENT_DATE) RETURNING id
				""", Long.class, name);
	}

	private long product(String name, String category, int price) {
		return db.queryForObject("INSERT INTO product (name, category, price_cents) VALUES (?, ?, ?) RETURNING id",
				Long.class, name, category, price);
	}

	private void offer(long event, long product) {
		db.update("INSERT INTO event_product (event_id, product_id) VALUES (?, ?)", event, product);
	}

	private long order(long event, String register, int number) {
		return db.queryForObject("""
				INSERT INTO orders (event_id, register, order_number) VALUES (?, ?, ?) RETURNING id
				""", Long.class, event, register, number);
	}

	private long waterOrder(int quantity) {
		long festival = event("Fest");
		long water = product("Wasser", "DRINK", 150);
		offer(festival, water);
		long order = order(festival, "F", 1);
		db.update(INSERT_ITEM, festival, order, water, 150, quantity);
		return order;
	}

	private void rejects(String sqlState, String sql, Object... args) {
		assertThatThrownBy(() -> db.update(sql, args))
				.isInstanceOf(DataIntegrityViolationException.class)
				.rootCause().isInstanceOfSatisfying(SQLException.class,
						error -> assertThat(error.getSQLState()).isEqualTo(sqlState));
	}
}
