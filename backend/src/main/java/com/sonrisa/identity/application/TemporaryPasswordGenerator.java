package com.sonrisa.identity.application;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Generates random temporary passwords that satisfy {@link PasswordPolicy}. */
public class TemporaryPasswordGenerator {

	private static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
	private static final String LOWER = "abcdefghijkmnpqrstuvwxyz";
	private static final String DIGITS = "23456789";
	private static final String ALL = UPPER + LOWER + DIGITS;

	private final SecureRandom random = new SecureRandom();
	private final int length;

	public TemporaryPasswordGenerator(int minLength) {
		this.length = Math.max(16, minLength);
	}

	public String generate() {
		List<Character> chars = new ArrayList<>(length);
		chars.add(pick(UPPER));
		chars.add(pick(LOWER));
		chars.add(pick(DIGITS));
		while (chars.size() < length) {
			chars.add(pick(ALL));
		}
		Collections.shuffle(chars, random);
		StringBuilder password = new StringBuilder(length);
		chars.forEach(password::append);
		return password.toString();
	}

	private char pick(String alphabet) {
		return alphabet.charAt(random.nextInt(alphabet.length()));
	}
}
