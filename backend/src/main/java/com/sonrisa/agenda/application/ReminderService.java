package com.sonrisa.agenda.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.agenda.domain.Appointment;
import com.sonrisa.agenda.domain.AppointmentStatus;
import com.sonrisa.agenda.domain.Reminder;
import com.sonrisa.agenda.persistence.AppointmentRepository;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.clinic.application.ClinicService;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.application.CommunicationCheck;
import com.sonrisa.patient.application.PatientBrief;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.shared.web.ApiException;

/**
 * Reminder SIMULATION (RF-015, FL-02, CA-06). No message ever leaves the application: a permitted reminder is only
 * recorded as SENT_SIMULATED with a draft text, a blocked one records the reason. A missing reply never confirms an
 * appointment; the draft carries no health or service information.
 */
@Service
public class ReminderService {

	static final String CHANNEL = "WHATSAPP";
	private static final Locale ES_CO = Locale.forLanguageTag("es-CO");
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", ES_CO);
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", ES_CO);

	private final AppointmentRepository repository;
	private final AppointmentService appointments;
	private final PatientService patients;
	private final ClinicService clinic;
	private final AgendaAudit audit;
	private final Clock clock;
	private final ExternalReminderGate externalReminders;

	ReminderService(AppointmentRepository repository, AppointmentService appointments, PatientService patients,
			ClinicService clinic, AgendaAudit audit, Clock clock, ExternalReminderGate externalReminders) {
		this.repository = repository;
		this.appointments = appointments;
		this.patients = patients;
		this.clinic = clinic;
		this.audit = audit;
		this.clock = clock;
		this.externalReminders = externalReminders;
	}

	/** Simulates the reminder on behalf of a user. */
	@Transactional
	public AppointmentView simulate(SonrisaUserDetails actor, UUID appointmentId) {
		simulateInternal(actor, appointmentId);
		return appointments.views(List.of(appointments.find(appointmentId)), true).get(0);
	}

	/** Appointments whose SCHEDULED reminder is due, for the optional simulation job. */
	@Transactional(readOnly = true)
	public List<UUID> dueAppointmentIds(int limit) {
		// While WhatsApp reminders are active they own the reminder: this simulation must not produce a second one.
		return externalReminders.active() ? List.of() : repository.dueReminderAppointmentIds(Instant.now(clock), limit);
	}

	/** Simulates one due reminder as the system (no user). Each call is its own transaction. */
	@Transactional
	public void simulateAsSystem(UUID appointmentId) {
		simulateInternal(null, appointmentId);
	}

	private void simulateInternal(SonrisaUserDetails actor, UUID appointmentId) {
		if (externalReminders.active()) {
			throw new ApiException(HttpStatus.CONFLICT,
					"Los recordatorios los gestiona la mensajería de WhatsApp: la simulación está desactivada mientras estén activos.");
		}
		Appointment appointment = appointments.lock(appointmentId);
		if (appointment.status() != AppointmentStatus.PROGRAMADA
				&& appointment.status() != AppointmentStatus.PENDIENTE_CONFIRMACION) {
			throw new ApiException(HttpStatus.CONFLICT, "La cita no admite recordatorio en su estado actual.");
		}
		Reminder reminder = repository.activeReminder(appointmentId)
				.filter(r -> Reminder.SCHEDULED.equals(r.status()))
				.orElseThrow(() -> new ApiException(HttpStatus.CONFLICT,
						"El recordatorio de la cita ya fue procesado o no está programado."));
		UUID actorId = actor == null ? null : actor.id();
		Instant now = Instant.now(clock);
		CommunicationCheck check = patients.communicationAllowed(appointment.patientId(), CHANNEL);
		Map<String, Object> extra = new LinkedHashMap<>();
		extra.put("reminderId", reminder.id().toString());
		extra.put("status", appointment.status().name());
		if (!check.allowed()) {
			repository.markReminder(reminder.id(), Reminder.BLOCKED, check.reason(), now, null);
			repository.insertEvent(appointmentId, "REMINDER_SIMULATED", appointment.status(), appointment.status(),
					null, null, null, null, "BLOCKED: " + check.reason(), actorId);
			extra.put("outcome", Reminder.BLOCKED);
			extra.put("blockedReason", check.reason());
			audit.record(AuditEventType.REMINDER_SIMULATED, actor, appointment, extra);
			return;
		}
		repository.markReminder(reminder.id(), Reminder.SENT_SIMULATED, null, now, preview(appointment));
		AppointmentStatus after = appointment.status();
		if (appointment.status() == AppointmentStatus.PROGRAMADA) {
			after = AppointmentStatus.PENDIENTE_CONFIRMACION;
			appointments.changeStatus(appointment, after, now, null);
		}
		repository.insertEvent(appointmentId, "REMINDER_SIMULATED", appointment.status(), after, null, null, null,
				null, null, actorId);
		extra.put("outcome", Reminder.SENT_SIMULATED);
		extra.put("toStatus", after.name());
		audit.record(AuditEventType.REMINDER_SIMULATED, actor, appointment, extra);
	}

	/** Draft text: first name, clinic name, date and time. [PENDIENTE] approval by the clinic. */
	private String preview(Appointment appointment) {
		PatientBrief patient = patients.briefs(List.of(appointment.patientId())).get(appointment.patientId());
		ZoneId zone = clinic.zone();
		var start = appointment.startsAt().atZone(zone);
		String name = patient == null ? "" : " " + patient.firstName();
		return "Hola" + name + ", le recordamos su cita en " + clinic.get().displayName() + " el "
				+ DATE.format(start) + " a las " + TIME.format(start) + ". Responda a este mensaje para confirmarla.";
	}
}
