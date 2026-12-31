package com.bestellsystem;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class OrderService {
	private final JdbcClient db;
	private final ApplicationEventPublisher events;

	OrderService(JdbcClient db, ApplicationEventPublisher events) {
		this.db = db;
		this.events = events;
	}

	record Cart(@NotEmpty(message = "Der Warenkorb ist leer.") List<@NotNull @Valid Line> items,
			Long expectedTotalCents) {}
	record Line(@Positive long productId, @Positive int quantity) {}
	record Item(long productId, String name, String category, int unitPriceCents, int quantity) {}
	record Receipt(long id, String orderNumber, String status, String paymentStatus, long totalCents, List<Item> items) {}
	private record Header(long id, String register, Integer orderNumber, String status, String paymentStatus) {}
	private record Offer(long productId, String name, String category, int priceCents) {}

	record OpenItem(String name, int quantity) {}
	record OpenOrder(long id, String orderNumber, String status, Instant createdAt, List<OpenItem> items) {}

	List<OpenOrder> registerOrders(String register) {
		return db.sql("""
				SELECT o.id AS order_id, o.register, o.order_number, o.status, o.created_at, i.product_name, i.quantity
				FROM orders o JOIN event e ON e.id = o.event_id JOIN order_item i ON i.order_id = o.id
				WHERE e.active AND o.status = 'OPEN' AND o.register = ?
				ORDER BY o.created_at, o.id, i.id
				""").param(register).query(this::queue);
	}

	List<OpenOrder> grill() {
		return db.sql("""
				SELECT g.* FROM open_grill_items g JOIN event e ON e.id = g.event_id
				WHERE e.active ORDER BY g.created_at, g.order_id, g.product_id
				""").query(this::queue);
	}

	private List<OpenOrder> queue(ResultSet rs) throws SQLException {
		var queue = new LinkedHashMap<Long, OpenOrder>();
		while (rs.next()) {
			long id = rs.getLong("order_id");
			if (!queue.containsKey(id)) {
				String number = number(rs.getString("register"), rs.getInt("order_number"));
				queue.put(id, new OpenOrder(id, number, rs.getString("status"),
						rs.getTimestamp("created_at").toInstant(), new ArrayList<>()));
			}
			queue.get(id).items().add(new OpenItem(rs.getString("product_name"), rs.getInt("quantity")));
		}
		return List.copyOf(queue.values());
	}

	record GrillQuantity(long productId, String name, long quantity) {}

	List<GrillQuantity> grillQuantities() {
		return db.sql("""
				SELECT g.product_id, g.product_name AS name, SUM(g.quantity) AS quantity
				FROM open_grill_items g JOIN event e ON e.id = g.event_id
				WHERE e.active GROUP BY g.product_id, g.product_name
				ORDER BY g.product_name, g.product_id
				""").query(GrillQuantity.class).list();
	}

	@Transactional
	public void complete(long id) {
		String register = db.sql("""
				UPDATE orders SET status = 'COMPLETED', completed_at = CURRENT_TIMESTAMP
				WHERE id = ? AND status = 'OPEN' AND event_id = (SELECT id FROM event WHERE active)
				RETURNING register
				""").param(id).query(String.class).optional().orElseThrow(() -> handoverError(id));
		if ("F".equals(register)) {
			db.sql("INSERT INTO grill_finish_notice (order_id) VALUES (?)").param(id).update();
		}
		events.publishEvent(new OrderChange(register, id, "ORDER_COMPLETED"));
	}

	record FinishNotice(long id, String orderNumber) {}

	List<FinishNotice> finished(String register) {
		return db.sql("""
				SELECT o.id, o.order_number
				FROM grill_finish_notice n JOIN orders o ON o.id = n.order_id JOIN event e ON e.id = o.event_id
				WHERE e.active AND o.register = ?
				ORDER BY o.completed_at, o.id
				""").param(register).query((rs, row) ->
						new FinishNotice(rs.getLong("id"), number(register, rs.getInt("order_number")))).list();
	}

	void markSeen(String register, long id) {
		db.sql("""
				DELETE FROM grill_finish_notice n USING orders o, event e
				WHERE n.order_id = o.id AND o.event_id = e.id AND e.active AND o.register = ? AND o.id = ?
				""").params(register, id).update();
	}

	private ResponseStatusException handoverError(long id) {
		boolean exists = db.sql("""
				SELECT EXISTS (SELECT FROM orders o JOIN event e ON e.id = o.event_id WHERE o.id = ? AND e.active)
				""").param(id).query(Boolean.class).single();
		if (!exists) {
			return new ResponseStatusException(HttpStatus.NOT_FOUND, "Bestellung im aktiven Fest nicht gefunden.");
		}
		return new ResponseStatusException(HttpStatus.CONFLICT, "Die Bestellung ist bereits abgeschlossen.");
	}

	private String number(String register, int sequence) {
		return String.format(Locale.ROOT, "%s%03d", register, sequence);
	}

	@Transactional
	public Receipt create(String register, UUID key, Cart cart) {
		// Serialize the duplicate check and number allocation until this transaction commits.
		long festival = db.sql("SELECT id FROM event WHERE active FOR UPDATE").query(Long.class)
				.optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Kein aktives Fest"));
		var existing = db.sql("""
				SELECT id, register, order_number, status, payment_status
				FROM orders WHERE event_id = ? AND register = ? AND request_id = ?
				""").params(festival, register, key).query(Header.class).optional();
		if (existing.isPresent()) {
			return replay(existing.get(), cart);
		}

		List<Item> items = priceItems(festival, cart.items());
		long total = totalCents(items);
		if (cart.expectedTotalCents() != null && cart.expectedTotalCents() != total) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Preis geändert. Bitte den Warenkorb erneut prüfen.");
		}
		boolean drinksOnly = items.stream().allMatch(item -> item.category().equals("DRINK"));
		Header header = db.sql("""
				INSERT INTO orders (event_id, register, request_id, order_number, status, completed_at)
				SELECT :festival, :register, :key,
				       CASE WHEN NOT :drinksOnly THEN COALESCE(MAX(order_number), 0) + 1 END,
				       :status, CASE WHEN :drinksOnly THEN CURRENT_TIMESTAMP END
				FROM orders WHERE event_id = :festival AND register = :register
				RETURNING id, register, order_number, status, payment_status
				""").param("festival", festival).param("register", register).param("key", key)
				.param("status", drinksOnly ? "COMPLETED" : "OPEN").param("drinksOnly", drinksOnly)
				.query(Header.class).single();

		for (Item item : items) {
			db.sql("""
					INSERT INTO order_item (event_id, order_id, product_id, product_name, category, unit_price_cents, quantity)
					VALUES (?, ?, ?, ?, ?, ?, ?)
					""").params(festival, header.id(), item.productId(), item.name(), item.category(),
							item.unitPriceCents(), item.quantity()).update();
		}
		if (!drinksOnly) {
			events.publishEvent(new OrderChange(register, header.id(), "ORDER_CREATED"));
		}
		return receipt(header, items, total);
	}

	private List<Item> priceItems(long festival, List<Line> lines) {
		// Read the entire cart from one menu snapshot, including any event-specific prices.
		var offers = db.sql("""
				SELECT product_id, name, category, price_cents FROM event_menu
				WHERE event_id = :festival AND product_id IN (:ids)
				""").param("festival", festival).param("ids", lines.stream().map(Line::productId).distinct().toList())
				.query(Offer.class).list().stream().collect(Collectors.toMap(Offer::productId, Function.identity()));
		return lines.stream().map(line -> {
			Offer offer = offers.get(line.productId());
			if (offer == null) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Produkt nicht mehr verfügbar");
			}
			return new Item(offer.productId(), offer.name(), offer.category(), offer.priceCents(), line.quantity());
		}).toList();
	}

	private Receipt replay(Header header, Cart cart) {
		List<Item> items = db.sql("""
				SELECT product_id, product_name AS name, category, unit_price_cents, quantity
				FROM order_item WHERE order_id = ? ORDER BY id
				""").param(header.id()).query(Item.class).list();
		var original = items.stream().map(item -> new Line(item.productId(), item.quantity())).toList();
		if (!original.equals(cart.items())) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Anfrageschlüssel bereits verwendet");
		}
		return receipt(header, items, totalCents(items));
	}

	private long totalCents(List<Item> items) {
		try {
			return items.stream().mapToLong(item -> (long) item.unitPriceCents() * item.quantity())
					.reduce(0L, Math::addExact);
		} catch (ArithmeticException overflow) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Bestellsumme zu groß");
		}
	}

	private Receipt receipt(Header header, List<Item> items, long total) {
		String number = header.orderNumber() == null ? null : number(header.register(), header.orderNumber());
		return new Receipt(header.id(), number, header.status(), header.paymentStatus(), total, items);
	}
}
