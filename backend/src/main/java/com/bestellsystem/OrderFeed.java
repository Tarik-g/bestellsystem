package com.bestellsystem;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@EnableWebSocket
class OrderFeed extends TextWebSocketHandler implements WebSocketConfigurer {
	private final ConcurrentMap<String, WebSocketSession> clients = new ConcurrentHashMap<>();
	private final ObjectMapper json;

	OrderFeed(ObjectMapper json) {
		this.json = json;
	}

	@Override
	public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
		registry.addHandler(this, "/api/orders/live");
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession socket) {
		var client = new ConcurrentWebSocketSessionDecorator(socket, 5000, 65536);
		clients.put(socket.getId(), client);
		send(client, new TextMessage("{\"type\":\"READY\"}"));
	}

	@Override
	protected void handleTextMessage(WebSocketSession socket, TextMessage message) throws IOException {
		if (!"PING".equals(message.getPayload())) {
			socket.close(CloseStatus.NOT_ACCEPTABLE);
			return;
		}
		var client = clients.get(socket.getId());
		if (client != null) {
			send(client, new TextMessage("{\"type\":\"PONG\"}"));
		}
	}

	@Override
	public void afterConnectionClosed(WebSocketSession socket, CloseStatus status) {
		clients.remove(socket.getId());
	}

	private record Notification(String type, long orderId) {}

	@TransactionalEventListener
	void onOrderChange(OrderChange change) {
		var message = new TextMessage(json.writeValueAsString(new Notification(change.type(), change.orderId())));
		for (var client : clients.values()) {
			String role = client.getPrincipal().getName();
			if (role.equals("GRILL") || role.equals(change.register())) {
				send(client, message);
			}
		}
	}

	@TransactionalEventListener
	void onMenuChanged(MenuChanged change) {
		var message = new TextMessage("{\"type\":\"MENU_CHANGED\"}");
		for (var client : clients.values()) {
			String role = client.getPrincipal().getName();
			if (role.equals("F") || role.equals("M")) {
				send(client, message);
			}
		}
	}

	private void send(WebSocketSession client, TextMessage message) {
		try {
			client.sendMessage(message);
		} catch (IOException | RuntimeException error) {
			clients.remove(client.getId());
			try {
				client.close();
			} catch (IOException ignored) {
				// Already disconnected.
			}
		}
	}
}
