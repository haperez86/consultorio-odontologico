package com.sonrisa.patient.application;

import java.util.UUID;

/** Minimal patient view for other modules. */
public record PatientBrief(UUID id, String firstName, String lastName, boolean active) {
}
