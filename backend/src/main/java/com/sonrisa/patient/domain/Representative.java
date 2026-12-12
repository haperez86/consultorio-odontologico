package com.sonrisa.patient.domain;

import java.time.LocalDate;
import java.util.UUID;

/** Representative or guardian of a patient (RF-008). */
public record Representative(
		UUID id,
		UUID patientId,
		String fullName,
		String documentType,
		String documentNumber,
		String relationship,
		String phone,
		String email,
		String address,
		LocalDate validFrom,
		LocalDate validUntil,
		boolean active) {
}
