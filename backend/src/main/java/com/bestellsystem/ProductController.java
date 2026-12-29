package com.bestellsystem;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ProductController {
	private final JdbcClient db;

	ProductController(JdbcClient db) {
		this.db = db;
	}

	record MenuItem(long id, String name, String category, int priceCents) {}

	@GetMapping("/api/products")
	List<MenuItem> menu() {
		return db.sql("""
				SELECT m.product_id AS id, m.name, m.category, m.price_cents
				FROM event_menu m JOIN event e ON e.id = m.event_id
				WHERE e.active ORDER BY m.name, m.product_id
				""").query(MenuItem.class).list();
	}
}
