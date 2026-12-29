package com.sonrisa.identity.application;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.springframework.http.HttpStatus;

import com.sonrisa.shared.web.ApiException;

/**
 * Minimum password policy: at least {@code minLength} characters, at most 72 bytes (BCrypt limit), at least
 * one letter and one digit, and different from the username.
 */
public class PasswordPolicy {

	static final int BCRYPT_MAX_BYTES = 72;

	private final int minLength;

	public PasswordPolicy(int minLength) {
		this.minLength = minLength;
	}

	public int minLength() {
		return minLength;
	}

	public List<String> violations(String password, String username) {
		List<String> violations = new ArrayList<>();
		if (password == null || password.length() < minLength) {
			violations.add("debe tener al menos " + minLength + " caracteres");
			return violations;
		}
		if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
			violations.add("no puede superar " + BCRYPT_MAX_BYTES + " bytes");
		}
		if (password.chars().noneMatch(Character::isLetter)) {
			violations.add("debe incluir al menos una letra");
		}
		if (password.chars().noneMatch(Character::isDigit)) {
			violations.add("debe incluir al menos un número");
		}
		if (username != null && password.equalsIgnoreCase(username)) {
			violations.add("no puede ser igual al nombre de usuario");
		}
		return violations;
	}

	/** @throws ApiException 400 with a Spanish message when the password is not acceptable. */
	public void requireValid(String password, String username) {
		List<String> violations = violations(password, username);
		if (!violations.isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST,
					"La contraseña no cumple la política: " + String.join("; ", violations) + ".");
		}
	}
}
