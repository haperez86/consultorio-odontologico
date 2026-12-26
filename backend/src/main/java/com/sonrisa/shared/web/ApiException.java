package com.sonrisa.shared.web;

import org.springframework.http.HttpStatus;

/** Business error translated to a Spanish {@code ProblemDetail}. */
public class ApiException extends RuntimeException {

	private static final long serialVersionUID = 1L;

	private final HttpStatus status;
	private final String code;

	public ApiException(HttpStatus status, String detail) {
		this(status, detail, null);
	}

	/** {@code code} lets the client act on the refusal without reading its text. */
	public ApiException(HttpStatus status, String detail, String code) {
		super(detail);
		this.status = status;
		this.code = code;
	}

	public String code() {
		return code;
	}

	public HttpStatus status() {
		return status;
	}
}
