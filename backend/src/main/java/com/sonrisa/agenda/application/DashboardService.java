package com.sonrisa.agenda.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.agenda.domain.AppointmentStatus;
import com.sonrisa.agenda.persistence.AppointmentRepository;
import com.sonrisa.clinical.application.ActiveTreatments;
import com.sonrisa.clinic.application.ClinicService;
import com.sonrisa.documents.issuance.PendingDocuments;
import com.sonrisa.finance.reports.application.ReportService;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.application.PatientService;

/** Operational panel (specification section 5): agenda indicators for "today" in the clinic time zone. */
@Service
public class DashboardService {

	private static final int PENDING_ITEMS = 10;
	private static final Set<AppointmentStatus> UPCOMING = EnumSet.of(AppointmentStatus.PROGRAMADA,
			AppointmentStatus.PENDIENTE_CONFIRMACION, AppointmentStatus.CONFIRMADA, AppointmentStatus.EN_RECEPCION,
			AppointmentStatus.EN_ATENCION);

	/** {@code minorsWithoutRepresentative} is {@code null} when the actor cannot read patients. */
	public record Dashboard(LocalDate date, ZoneId zone, Map<AppointmentStatus, Long> byStatus, long total,
			List<AppointmentView> today, AppointmentView next, long pendingCount, List<AppointmentView> pending,
			long remindersBlocked, Long minorsWithoutRepresentative, Long documentsAwaitingSignature, Long activeTreatments,
			String outstandingBalance) {
	}

	private final AppointmentRepository repository;
	private final AppointmentService appointments;
	private final PatientService patients;
	private final ClinicService clinic;
	private final Clock clock;
	private final PendingDocuments documents;
	private final ActiveTreatments treatments;
	private final ReportService finance;

	DashboardService(AppointmentRepository repository, AppointmentService appointments, PatientService patients,
			ClinicService clinic, Clock clock, PendingDocuments documents, ActiveTreatments treatments,
			ReportService finance) {
		this.repository = repository;
		this.appointments = appointments;
		this.patients = patients;
		this.clinic = clinic;
		this.clock = clock;
		this.documents = documents;
		this.treatments = treatments;
		this.finance = finance;
	}

	@Transactional(readOnly = true)
	public Dashboard build(SonrisaUserDetails actor) {
		ZoneId zone = clinic.zone();
		Instant now = Instant.now(clock);
		LocalDate date = LocalDate.now(clock.withZone(zone));
		Instant from = date.atStartOfDay(zone).toInstant();
		Instant to = date.plusDays(1).atStartOfDay(zone).toInstant();

		Map<AppointmentStatus, Long> byStatus = new EnumMap<>(AppointmentStatus.class);
		Map<AppointmentStatus, Long> counted = repository.countByStatus(from, to);
		long total = 0;
		for (AppointmentStatus status : AppointmentStatus.values()) {
			long n = counted.getOrDefault(status, 0L);
			byStatus.put(status, n);
			total += n;
		}
		List<AppointmentView> today = appointments.viewsOf(repository.list(from, to, null, null));
		AppointmentView next = today.stream()
				.filter(v -> UPCOMING.contains(v.appointment().status()) && !v.appointment().endsAt().isBefore(now))
				.findFirst().orElse(null);
		List<AppointmentView> pending = appointments.viewsOf(repository.pendingConfirmation(now, PENDING_ITEMS));
		Long minors = actor.permissions().contains("patient:read") ? patients.countMinorsWithoutRepresentative() : null;
		return new Dashboard(date, zone, byStatus, total, today, next, repository.countPendingConfirmation(now),
				pending, repository.countFutureBlockedReminders(now), minors,
				// Each figure only for who may read its module; null hides it.
				actor.permissions().contains("document:read") ? documents.countAwaitingSignature() : null,
				actor.permissions().contains("clinical:read") ? treatments.count() : null,
				// The clinic-wide balance is a receivables report, not the day-to-day reading of one patient's account.
				actor.permissions().contains("finance:report:receivables") ? finance.outstandingTotal() : null);
	}
}
