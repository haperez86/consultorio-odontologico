package com.sonrisa.identity.application;

import com.sonrisa.shared.web.ApiException;

import org.springframework.http.HttpStatus;

/** Generic login failure: never reveals whether the account exists, is locked or disabled. */
public class InvalidCredentialsException extends ApiException {

	private static final long serialVersionUID = 1L;

	public InvalidCredentialsException() {
		super(HttpStatus.UNAUTHORIZED, "Usuario o contraseña incorrectos.");
	}
}
