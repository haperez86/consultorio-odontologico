package com.sonrisa.shared.web;

import org.springframework.http.HttpStatus;

/** Business error translated to a Spanish {@code ProblemDetail}. */
public class ApiException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final HttpStatus status;

	public ApiException(HttpStatus status, String detail) {
		super(detail);
		this.status = status;
	}

	public HttpStatus status() {
		return status;
	}
}
