package com.sonrisa.agenda;

import static com.sonrisa.agenda.domain.AppointmentStatus.CANCELADA;
import static com.sonrisa.agenda.domain.AppointmentStatus.COMPLETADA;
import static com.sonrisa.agenda.domain.AppointmentStatus.CONFIRMADA;
import static com.sonrisa.agenda.domain.AppointmentStatus.EN_ATENCION;
import static com.sonrisa.agenda.domain.AppointmentStatus.EN_RECEPCION;
import static com.sonrisa.agenda.domain.AppointmentStatus.NO_ASISTIO;
import static com.sonrisa.agenda.domain.AppointmentStatus.PENDIENTE_CONFIRMACION;
import static com.sonrisa.agenda.domain.AppointmentStatus.PROGRAMADA;
import static com.sonrisa.agenda.domain.AppointmentStatus.REPROGRAMADA;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.sonrisa.agenda.domain.AppointmentStateMachine;
import com.sonrisa.agenda.domain.AppointmentStatus;

class AppointmentStateMachineTest {

	/** Specification section 8.1, written independently of the implementation. */
	private static final Map<AppointmentStatus, Set<AppointmentStatus>> EXPECTED = Map.of(
			PROGRAMADA, Set.of(PENDIENTE_CONFIRMACION, CANCELADA),
			PENDIENTE_CONFIRMACION, Set.of(CONFIRMADA, CANCELADA),
			CONFIRMADA, Set.of(EN_RECEPCION, CANCELADA, NO_ASISTIO),
			EN_RECEPCION, Set.of(EN_ATENCION, CANCELADA),
			EN_ATENCION, Set.of(COMPLETADA),
			COMPLETADA, Set.of(),
			CANCELADA, Set.of(),
			REPROGRAMADA, Set.of(),
			NO_ASISTIO, Set.of());

	@Test
	void everyPairMatchesTheSpecification() {
		for (AppointmentStatus from : AppointmentStatus.values()) {
			for (AppointmentStatus to : AppointmentStatus.values()) {
				assertThat(AppointmentStateMachine.canTransition(from, to))
						.as(from + " -> " + to).isEqualTo(EXPECTED.get(from).contains(to));
			}
		}
	}

	@Test
	void reprogramadaIsNeverReachableByTransition() {
		for (AppointmentStatus from : AppointmentStatus.values()) {
			assertThat(AppointmentStateMachine.canTransition(from, REPROGRAMADA)).as(from.name()).isFalse();
		}
	}

	@Test
	void finalStatesHaveNoExit() {
		for (AppointmentStatus status : EnumSet.of(COMPLETADA, CANCELADA, REPROGRAMADA, NO_ASISTIO)) {
			assertThat(AppointmentStateMachine.allowedFrom(status)).as(status.name()).isEmpty();
		}
	}

	@Test
	void attendingNeedsTheAttendPermissionAndTheRestNeedsWrite() {
		for (AppointmentStatus to : AppointmentStatus.values()) {
			String expected = to == EN_ATENCION || to == COMPLETADA ? "appointment:attend" : "appointment:write";
			assertThat(AppointmentStateMachine.requiredPermission(to)).as(to.name()).isEqualTo(expected);
		}
	}

	@Test
	void occupyingStatesMatchTheExclusionConstraint() {
		assertThat(EnumSet.allOf(AppointmentStatus.class).stream().filter(AppointmentStatus::occupiesSlot).toList())
				.containsExactlyInAnyOrder(PROGRAMADA, PENDIENTE_CONFIRMACION, CONFIRMADA, EN_RECEPCION, EN_ATENCION,
						COMPLETADA);
	}

	@Test
	void onlyOpenStatesAreEditableAndOnlyConfirmedOnesAreReschedulable() {
		for (AppointmentStatus status : AppointmentStatus.values()) {
			assertThat(AppointmentStateMachine.editable(status)).as(status.name())
					.isEqualTo(Set.of(PROGRAMADA, PENDIENTE_CONFIRMACION, CONFIRMADA).contains(status));
			assertThat(AppointmentStateMachine.reschedulable(status)).as(status.name())
					.isEqualTo(Set.of(PENDIENTE_CONFIRMACION, CONFIRMADA).contains(status));
		}
	}
}
