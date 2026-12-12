package com.sonrisa.agenda.domain;

import java.util.EnumSet;
import java.util.Set;

/** Appointment states (specification section 8.1). */
public enum AppointmentStatus {
	PROGRAMADA,
	PENDIENTE_CONFIRMACION,
	CONFIRMADA,
	EN_RECEPCION,
	EN_ATENCION,
	COMPLETADA,
	CANCELADA,
	REPROGRAMADA,
	NO_ASISTIO;

	/** States whose time range blocks the agenda. Must match the exclusion constraint of V11. */
	private static final Set<AppointmentStatus> OCCUPYING = EnumSet.of(PROGRAMADA, PENDIENTE_CONFIRMACION, CONFIRMADA,
			EN_RECEPCION, EN_ATENCION, COMPLETADA);

	public boolean occupiesSlot() {
		return OCCUPYING.contains(this);
	}
}
