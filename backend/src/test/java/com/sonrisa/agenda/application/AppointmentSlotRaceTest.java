package com.sonrisa.agenda.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.http.HttpStatus;

import com.sonrisa.agenda.persistence.AppointmentRepository;
import com.sonrisa.catalog.application.CatalogService;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.shared.web.ApiException;

/**
 * Two overlapping reservations inserted at the same time can wait on each other's exclusion check, and PostgreSQL then
 * aborts one of them with a deadlock. That must be reported as "slot taken" (409), exactly like a plain overlap.
 */
class AppointmentSlotRaceTest {

	private final AppointmentRepository repository = mock(AppointmentRepository.class);
	private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
	private final AppointmentService service = new AppointmentService(repository, mock(PatientService.class),
			mock(CatalogService.class), mock(AgendaAudit.class), Clock.systemUTC(), 24, events, mock(ConfirmationService.class));

	private static AppointmentCommand.Create command() {
		return new AppointmentCommand.Create(UUID.randomUUID(), null, "Control", Instant.parse("2041-01-01T10:00:00Z"), 30,
				null);
	}

	private static SonrisaUserDetails actor() {
		SonrisaUserDetails actor = mock(SonrisaUserDetails.class);
		when(actor.id()).thenReturn(UUID.randomUUID());
		return actor;
	}

	private void insertFailsWith(RuntimeException failure) {
		org.mockito.Mockito.doThrow(failure).when(repository).insert(any(), any(), any(), any(), any(), any(), any(), any(),
				any());
	}

	@Test
	void aDeadlockOnOverlappingInsertsIsReportedAsSlotTaken() {
		insertFailsWith(new DeadlockLoserDataAccessException("deadlock detected", null));
		assertThatThrownBy(() -> service.create(actor(), command())).isInstanceOfSatisfying(ApiException.class, ex -> {
			assertThat(ex.status()).isEqualTo(HttpStatus.CONFLICT);
			assertThat(ex.getMessage()).isEqualTo(AppointmentService.SLOT_TAKEN);
		});
		verify(events, never()).publishEvent(any(Object.class));
	}

	@Test
	void otherIntegrityFailuresAreStillNotMistakenForASlotConflict() {
		insertFailsWith(new DataIntegrityViolationException("other constraint"));
		assertThatThrownBy(() -> service.create(actor(), command())).isInstanceOf(DataIntegrityViolationException.class);
	}
}
