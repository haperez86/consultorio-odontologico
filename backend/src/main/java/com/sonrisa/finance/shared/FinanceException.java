package com.sonrisa.finance.shared;

import org.springframework.http.HttpStatus;

import com.sonrisa.shared.web.ApiException;

/** Business error of the finance module: a Spanish message plus a machine readable {@code code} in the problem body. */
public class FinanceException extends ApiException {

	private static final long serialVersionUID = 1L;

	private final String code;

	public FinanceException(HttpStatus status, String code, String detail) {
		super(status, detail);
		this.code = code;
	}

	/** Plain 422 (validation) without a specific code. */
	public static FinanceException invalid(String detail) {
		return new FinanceException(HttpStatus.UNPROCESSABLE_ENTITY, "INVALID", detail);
	}

	public String code() {
		return code;
	}
}
