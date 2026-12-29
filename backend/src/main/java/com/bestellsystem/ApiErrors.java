package com.bestellsystem;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
class ApiErrors {
	@ExceptionHandler(MethodArgumentNotValidException.class)
	@ResponseStatus(HttpStatus.BAD_REQUEST)
	Map<String, Object> invalidFields(MethodArgumentNotValidException ex) {
		var errors = new LinkedHashMap<String, String>();
		for (var field : ex.getBindingResult().getFieldErrors()) {
			errors.putIfAbsent(field.getField(), field.getDefaultMessage());
		}
		return Map.of("errors", errors);
	}
}
