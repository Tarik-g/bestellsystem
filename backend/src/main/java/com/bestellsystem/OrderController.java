package com.bestellsystem;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
class OrderController {
	private final OrderService orders;

	OrderController(OrderService orders) {
		this.orders = orders;
	}

	@ExceptionHandler(ResponseStatusException.class)
	ProblemDetail orderError(ResponseStatusException error) {
		return error.getBody();
	}

	@GetMapping("/api/grill/orders")
	List<OrderService.OpenOrder> grill() {
		return orders.grill();
	}

	@GetMapping("/api/orders")
	List<OrderService.OpenOrder> register(Authentication user) {
		return orders.registerOrders(user.getName());
	}

	@GetMapping("/api/orders/finished")
	List<OrderService.FinishNotice> finished(Authentication user) {
		return orders.finished(user.getName());
	}

	@PostMapping("/api/orders/finished/{id}/seen")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void seen(Authentication user, @PathVariable("id") long id) {
		orders.markSeen(user.getName(), id);
	}

	@GetMapping("/api/grill/quantities")
	List<OrderService.GrillQuantity> quantities() {
		return orders.grillQuantities();
	}

	@PostMapping("/api/grill/orders/{id}/complete")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void complete(@PathVariable("id") long id) {
		orders.complete(id);
	}

	@PostMapping("/api/orders")
	@ResponseStatus(HttpStatus.CREATED)
	OrderService.Receipt create(Authentication user, @RequestHeader("Idempotency-Key") UUID key,
			@Valid @RequestBody OrderService.Cart cart) {
		return orders.create(user.getName(), key, cart);
	}
}
