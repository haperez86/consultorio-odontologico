package com.sonrisa.patient.web;

/** Validation constants and small helpers shared by the patient controllers. */
final class Fields {

	static final String PHONE = "^(\\+?[0-9][0-9 ()-]{5,28}[0-9])?$";
	static final String DOCUMENT_NUMBER = "^[A-Za-z0-9][A-Za-z0-9 .-]*$";

	private Fields() {
	}

	static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}
}
