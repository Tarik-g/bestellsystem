package com.bestellsystem;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Exercise the HTTP validation contract without a server or database.
class OrderValidationTests {
	private final MockMvc api = MockMvcBuilders.standaloneSetup(new OrderController(mock(OrderService.class)))
			.setControllerAdvice(new ApiErrors()).build();

	@Test
	void invalidPositionsReportAllAffectedFieldsTogether() throws Exception {
		api.perform(post("/api/orders")
				.header("Idempotency-Key", UUID.randomUUID())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"items":[{"productId":5,"quantity":0},{"productId":-1,"quantity":1}]}
						"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors['items[0].quantity']").isNotEmpty())
				.andExpect(jsonPath("$.errors['items[1].productId']").isNotEmpty());
	}
}
