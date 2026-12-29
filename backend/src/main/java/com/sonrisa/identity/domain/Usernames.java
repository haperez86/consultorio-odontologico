package com.sonrisa.identity.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/** Rules of the sign-in name; the database enforces the same ones. */
public final class Usernames {

	private static final Pattern FORMAT = Pattern.compile("[a-z0-9._-]{3,40}");

	private Usernames() {
	}

	public static String normalize(String username) {
		return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
	}

	/** @param normalized the result of {@link #normalize} */
	public static boolean isValid(String normalized) {
		return FORMAT.matcher(normalized).matches();
	}
}
