package com.sonrisa.agenda.application;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.sonrisa.agenda.domain.Appointment;
import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/** Audit entries of the agenda: ids and states only, never names, notes or message text. Runs in the caller's transaction. */
@Component
class AgendaAudit {

	private final AuditService audit;

	AgendaAudit(AuditService audit) {
		this.audit = audit;
	}

	/** {@code actor} is {@code null} for the simulation job. */
	void record(AuditEventType type, SonrisaUserDetails actor, Appointment appointment, Map<String, Object> extra) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("area", "appointment");
		details.put("appointmentId", appointment.id().toString());
		details.put("patientId", appointment.patientId().toString());
		if (extra != null) {
			details.putAll(extra);
		}
		audit.record(type, AuditOutcome.SUCCESS, actor == null ? null : actor.id(),
				actor == null ? null : actor.username(), null, details);
	}
}
