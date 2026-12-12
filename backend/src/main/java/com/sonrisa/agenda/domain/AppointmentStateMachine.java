package com.sonrisa.agenda.domain;

import static com.sonrisa.agenda.domain.AppointmentStatus.CANCELADA;
import static com.sonrisa.agenda.domain.AppointmentStatus.COMPLETADA;
import static com.sonrisa.agenda.domain.AppointmentStatus.CONFIRMADA;
import static com.sonrisa.agenda.domain.AppointmentStatus.EN_ATENCION;
import static com.sonrisa.agenda.domain.AppointmentStatus.EN_RECEPCION;
import static com.sonrisa.agenda.domain.AppointmentStatus.NO_ASISTIO;
import static com.sonrisa.agenda.domain.AppointmentStatus.PENDIENTE_CONFIRMACION;
import static com.sonrisa.agenda.domain.AppointmentStatus.PROGRAMADA;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Valid state transitions (specification section 8.1). REPROGRAMADA is never reachable through a plain transition:
 * it is only set by the reschedule operation. COMPLETADA, CANCELADA, REPROGRAMADA and NO_ASISTIO are final in F1.
 */
public final class AppointmentStateMachine {

	public static final String PERMISSION_WRITE = "appointment:write";
	public static final String PERMISSION_ATTEND = "appointment:attend";

	private static final Map<AppointmentStatus, Set<AppointmentStatus>> TRANSITIONS = new EnumMap<>(
			AppointmentStatus.class);

	static {
		for (AppointmentStatus status : AppointmentStatus.values()) {
			TRANSITIONS.put(status, EnumSet.noneOf(AppointmentStatus.class));
		}
		TRANSITIONS.get(PROGRAMADA).addAll(Set.of(PENDIENTE_CONFIRMACION, CANCELADA));
		TRANSITIONS.get(PENDIENTE_CONFIRMACION).addAll(Set.of(CONFIRMADA, CANCELADA));
		TRANSITIONS.get(CONFIRMADA).addAll(Set.of(EN_RECEPCION, CANCELADA, NO_ASISTIO));
		TRANSITIONS.get(EN_RECEPCION).addAll(Set.of(EN_ATENCION, CANCELADA));
		TRANSITIONS.get(EN_ATENCION).add(COMPLETADA);
	}

	private AppointmentStateMachine() {
	}

	public static boolean canTransition(AppointmentStatus from, AppointmentStatus to) {
		return TRANSITIONS.get(from).contains(to);
	}

	public static Set<AppointmentStatus> allowedFrom(AppointmentStatus from) {
		return Set.copyOf(TRANSITIONS.get(from));
	}

	/** Permission needed to move an appointment into {@code to}: attending belongs to the dentist. */
	public static String requiredPermission(AppointmentStatus to) {
		return to == EN_ATENCION || to == COMPLETADA ? PERMISSION_ATTEND : PERMISSION_WRITE;
	}

	/** Only these states allow editing details and rescheduling-style changes. */
	public static boolean editable(AppointmentStatus status) {
		return status == PROGRAMADA || status == PENDIENTE_CONFIRMACION || status == CONFIRMADA;
	}

	public static boolean reschedulable(AppointmentStatus status) {
		return status == PENDIENTE_CONFIRMACION || status == CONFIRMADA;
	}
}
