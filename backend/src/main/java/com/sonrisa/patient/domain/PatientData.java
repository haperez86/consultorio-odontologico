package com.sonrisa.patient.domain;

import java.time.LocalDate;

/** Editable patient fields, already trimmed (empty optionals are {@code null}). */
public record PatientData(
		String documentType,
		String documentNumber,
		String firstName,
		String lastName,
		LocalDate birthDate,
		String sex,
		String phone,
		String secondaryPhone,
		String email,
		String address,
		String city,
		String duplicateJustification) {
}
