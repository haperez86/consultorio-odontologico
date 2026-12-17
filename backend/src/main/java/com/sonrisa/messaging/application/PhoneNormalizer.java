package com.sonrisa.messaging.application;

import java.util.Optional;

/** Turns a free-text phone into E.164 and masks it for the UI. The number itself is never persisted nor logged. */
final class PhoneNormalizer {

	private PhoneNormalizer() {
	}

	static Optional<String> toE164(String raw, String defaultCountryCode) {
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		boolean international = raw.trim().startsWith("+");
		String digits = raw.replaceAll("\\D", "");
		if (international) {
			return digits.length() >= 8 && digits.length() <= 15 ? Optional.of("+" + digits) : Optional.empty();
		}
		String cc = defaultCountryCode == null ? "" : defaultCountryCode.replaceAll("\\D", "");
		if (!cc.isEmpty() && digits.length() == 10) {
			return Optional.of("+" + cc + digits);
		}
		if (!cc.isEmpty() && digits.startsWith(cc) && digits.length() >= cc.length() + 8 && digits.length() <= 15) {
			return Optional.of("+" + digits);
		}
		return Optional.empty();
	}

	/** {@code +57 *** *** 6122}: country hint and last four digits only. */
	static String mask(String e164) {
		String digits = e164.substring(1);
		return "+" + digits.substring(0, 2) + " *** *** " + digits.substring(digits.length() - 4);
	}
}
