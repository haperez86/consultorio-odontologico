package com.sonrisa.finance.shared;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.sonrisa.shared.web.Problems;

/** Adds the {@code code} property to the finance problems; runs before the generic handler of {@code ApiException}. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class FinanceExceptionHandler {

	@ExceptionHandler(FinanceException.class)
	ResponseEntity<ProblemDetail> handle(FinanceException ex) {
		ProblemDetail problem = Problems.of(ex.status(), ex.getMessage());
		problem.setProperty("code", ex.code());
		return ResponseEntity.status(problem.getStatus()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
	}
}
