package com.sonrisa.agenda.web;

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.sonrisa.agenda.application.AppointmentView;
import com.sonrisa.agenda.application.DashboardService;
import com.sonrisa.agenda.application.DashboardService.Dashboard;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Operational panel. */
@RestController
@RequestMapping("/api/dashboard")
class DashboardController {

	private final DashboardService service;

	DashboardController(DashboardService service) {
		this.service = service;
	}

	record Item(UUID id, Instant startsAt, Instant endsAt, String patientName, String serviceName, String status,
			String reminderStatus) {

		static Item of(AppointmentView v) {
			var a = v.appointment();
			String patient = v.patient() == null ? null : (v.patient().firstName() + " " + v.patient().lastName()).strip();
			String serviceName = v.service() != null ? v.service().name() : a.reason();
			return new Item(a.id(), a.startsAt(), a.endsAt(), patient, serviceName, a.status().name(),
					v.reminder() == null ? null : v.reminder().status());
		}
	}

	record Today(long total, Map<String, Long> byStatus, List<Item> appointments, Item next) {
	}

	record Pending(long count, List<Item> items) {
	}

	record DashboardResponse(LocalDate date, String timezone, Today today, Pending pendingConfirmation,
			long remindersBlocked, Long minorsWithoutRepresentative, Long documentsAwaitingSignature, Long activeTreatments,
			String outstandingBalance) {
	}

	@GetMapping
	@PreAuthorize("hasAuthority('dashboard:read')")
	DashboardResponse get(@AuthenticationPrincipal SonrisaUserDetails actor) {
		Dashboard d = service.build(actor);
		Map<String, Long> byStatus = new LinkedHashMap<>();
		d.byStatus().forEach((status, n) -> byStatus.put(status.name(), n));
		return new DashboardResponse(d.date(), d.zone().getId(),
				new Today(d.total(), byStatus, d.today().stream().map(Item::of).toList(),
						d.next() == null ? null : Item.of(d.next())),
				new Pending(d.pendingCount(), d.pending().stream().map(Item::of).toList()), d.remindersBlocked(),
				d.minorsWithoutRepresentative(), d.documentsAwaitingSignature(), d.activeTreatments(), d.outstandingBalance());
	}
}
