package com.sonrisa.patient.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.util.UUID;

/**
 * Administrative record of a patient. No clinical data. {@code hasActiveRepresentative} is true when an active
 * representative is in force on the date the record was loaded.
 */
public record Patient(
		UUID id,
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
		String status,
		Instant deactivatedAt,
		String deactivationReason,
		String duplicateJustification,
		boolean hasActiveRepresentative,
		Instant createdAt,
		Instant updatedAt) {

	/** Age of majority in Colombia. */
	public static final int AGE_OF_MAJORITY = 18;
	/** Oldest plausible age accepted for a birth date. */
	public static final int MAX_AGE = 120;
	public static final String ACTIVE = "ACTIVE";
	public static final String INACTIVE = "INACTIVE";

	public boolean active() {
		return ACTIVE.equals(status);
	}

	public int age(LocalDate today) {
		return ageOf(birthDate, today);
	}

	public boolean minor(LocalDate today) {
		return isMinor(birthDate, today);
	}

	public boolean needsRepresentative(LocalDate today) {
		return minor(today) && !hasActiveRepresentative;
	}

	public static int ageOf(LocalDate birthDate, LocalDate today) {
		return Period.between(birthDate, today).getYears();
	}

	public static boolean isMinor(LocalDate birthDate, LocalDate today) {
		return birthDate.isAfter(today.minusYears(AGE_OF_MAJORITY));
	}
}
