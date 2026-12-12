package com.sonrisa.clinical.core.application;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;

import com.sonrisa.shared.web.ApiException;

/** Shared small helpers of the clinical core services. */
final class Texts {

	static final String STALE = "El registro cambió mientras lo editabas. Recarga e inténtalo de nuevo.";

	private Texts() {
	}

	/** Trimmed text, or null when blank. */
	static String clean(String value) {
		if (value == null) {
			return null;
		}
		String trimmed = value.strip();
		return trimmed.isEmpty() ? null : trimmed;
	}

	static boolean has(String value) {
		return clean(value) != null;
	}

	static ApiException stale() {
		return new ApiException(HttpStatus.CONFLICT, STALE);
	}

	/** Audit details of a created entry: kind and ids only. */
	static Map<String, String> entry(String kind, UUID id) {
		return Map.of("kind", kind, "id", id.toString());
	}

	/** FDI tooth code: permanent 11-48 or primary 51-85. */
	static boolean validTooth(int code) {
		int quadrant = code / 10;
		int unit = code % 10;
		return (quadrant >= 1 && quadrant <= 4 && unit >= 1 && unit <= 8)
				|| (quadrant >= 5 && quadrant <= 8 && unit >= 1 && unit <= 5);
	}
}
