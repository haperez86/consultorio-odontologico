package com.sonrisa.agenda.domain;

/**
 * The patient's answer to the confirmation request. It is independent of {@link AppointmentStatus}: answering never changes
 * the operational state of the appointment (approved exception to FL-02 / RF-016).
 */
public enum ConfirmationStatus {
	/** Asked, no answer yet. */
	PENDIENTE,
	/** The patient tapped "Confirmar cita". */
	CONFIRMADA,
	/** The patient tapped "Rechazar cita". The clinic decides what to do with the appointment. */
	RECHAZADA,
	/** The request could not be delivered (no phone, no consent, blocked or failed message). */
	SIN_CONTACTO,
	/** The deadline passed without an answer. */
	VENCIDA;

	public boolean answered() {
		return this == CONFIRMADA || this == RECHAZADA;
	}
}
