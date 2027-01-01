package com.bestellsystem;

import java.math.BigDecimal;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin/products")
class AdminProductController {
	private final JdbcClient db;

	private final ApplicationEventPublisher events;

	AdminProductController(JdbcClient db, ApplicationEventPublisher events) {
		this.db = db;
		this.events = events;
	}

	record ProductInput(
			@NotBlank(message = "Bitte einen Produktnamen angeben.") String name,
			@NotNull(message = "Bitte eine Kategorie angeben.")
			@Pattern(regexp = "FOOD|DRINK", message = "Bitte FOOD oder DRINK wählen.") String category,
			@NotNull(message = "Bitte einen Preis angeben.") @CentAmount BigDecimal priceCents,
			@NotNull(message = "Bitte den Produktstatus angeben.") Boolean active) {}
	record Product(long id, String name, String category, int priceCents, boolean active) {}

	@GetMapping
	List<Product> catalog() {
		return db.sql("SELECT id, name, category, price_cents, active FROM product ORDER BY name, id")
				.query(Product.class).list();
	}

	@Transactional
	@PutMapping("/{id}")
	Product update(@PathVariable("id") long id, @Valid @RequestBody ProductInput input) {
		var product = db.sql("""
				UPDATE product SET name = ?, category = ?, price_cents = ?, active = ?
				WHERE id = ? RETURNING id, name, category, price_cents, active
				""").params(input.name().strip(), input.category(), input.priceCents().intValueExact(), input.active(), id)
				.query(Product.class).optional().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		events.publishEvent(new MenuChanged());
		return product;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Product create(@Valid @RequestBody ProductInput input) {
		return db.sql("""
				INSERT INTO product (name, category, price_cents, active)
				VALUES (?, ?, ?, ?) RETURNING id, name, category, price_cents, active
				""").params(input.name().strip(), input.category(), input.priceCents().intValueExact(), input.active())
				.query(Product.class).single();
	}
}
