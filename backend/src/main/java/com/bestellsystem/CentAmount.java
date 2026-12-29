package com.bestellsystem;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.ReportAsSingleViolation;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;

@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = {})
@ReportAsSingleViolation
@Positive
@Digits(integer = 10, fraction = 0)
@Max(Integer.MAX_VALUE)
@interface CentAmount {
	String message() default "Bitte einen Preis von 1 bis 2147483647 ganzen Cent angeben.";
	Class<?>[] groups() default {};
	Class<? extends Payload>[] payload() default {};
}
