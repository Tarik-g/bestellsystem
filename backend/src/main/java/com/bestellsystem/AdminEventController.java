package com.bestellsystem;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/events")
class AdminEventController {
	private final JdbcClient db;

	private final ApplicationEventPublisher events;

	AdminEventController(JdbcClient db, ApplicationEventPublisher events) {
		this.db = db;
		this.events = events;
	}

	record Event(long id, String name, LocalDate startDate, LocalDate endDate, boolean active) {}

	record OfferInput(@NotNull(message = "Bitte den Angebotsstatus angeben.") Boolean active,
			@CentAmount BigDecimal priceOverrideCents) {}
	record Offer(long productId, boolean active, Integer priceOverrideCents) {}

	record ProductSales(long productId, String name, long quantity, BigDecimal totalCents) {}
	record EventSales(long quantity, BigDecimal totalCents, List<ProductSales> products) {}

	@GetMapping("/{eventId}/sales")
	EventSales sales(@PathVariable("eventId") long eventId) {
		var products = db.sql("""
				SELECT i.product_id, i.product_name AS name, SUM(i.quantity) AS quantity,
				       SUM(CAST(i.unit_price_cents AS bigint) * i.quantity) AS total_cents
				FROM orders o JOIN order_item i ON i.order_id = o.id
				WHERE o.event_id = ? AND o.payment_status = 'PAID'
				GROUP BY i.product_id, i.product_name
				ORDER BY i.product_name, i.product_id
				""").param(eventId).query(ProductSales.class).list();
		long quantity = products.stream().mapToLong(ProductSales::quantity).sum();
		BigDecimal total = products.stream().map(ProductSales::totalCents).reduce(BigDecimal.ZERO, BigDecimal::add);
		return new EventSales(quantity, total, products);
	}

	@GetMapping("/{eventId}/products")
	List<Offer> offers(@PathVariable("eventId") long eventId) {
		return db.sql("""
				SELECT product_id, active, price_override_cents FROM event_product
				WHERE event_id = ? ORDER BY product_id
				""").param(eventId).query(Offer.class).list();
	}

	@Transactional
	@PutMapping("/{eventId}/products/{productId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void setOffer(@PathVariable("eventId") long eventId, @PathVariable("productId") long productId,
			@Valid @RequestBody OfferInput input) {
		Integer price = input.priceOverrideCents() == null ? null : input.priceOverrideCents().intValueExact();
		int updated = db.sql("""
				INSERT INTO event_product (event_id, product_id, active, price_override_cents)
				SELECT e.id, p.id, :active, :price FROM event e CROSS JOIN product p
				WHERE e.id = :event AND p.id = :product
				ON CONFLICT (event_id, product_id) DO UPDATE
				SET active = EXCLUDED.active, price_override_cents = EXCLUDED.price_override_cents
				""").param("active", input.active()).param("price", price)
				.param("event", eventId).param("product", productId).update();
		if (updated == 0) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		events.publishEvent(new MenuChanged());
	}

	@GetMapping
	List<Event> events() {
		return db.sql("SELECT id, name, start_date, end_date, active FROM event ORDER BY start_date DESC, id")
				.query(Event.class).list();
	}
}
