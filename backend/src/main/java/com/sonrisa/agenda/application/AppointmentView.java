package com.sonrisa.agenda.application;

import java.util.List;

import com.sonrisa.agenda.domain.Appointment;
import com.sonrisa.agenda.domain.AppointmentEvent;
import com.sonrisa.agenda.domain.ConfirmationSummary;
import com.sonrisa.agenda.domain.Reminder;
import com.sonrisa.catalog.application.ServiceSummary;
import com.sonrisa.patient.application.PatientBrief;

/** An appointment with its patient and service names and its reminder, ready to be presented. */
public record AppointmentView(Appointment appointment, PatientBrief patient, ServiceSummary service,
		Reminder reminder, ConfirmationSummary confirmation, List<AppointmentEvent> events) {

	/** Events are only loaded for the detail view; {@code null} otherwise. */
	public boolean detailed() {
		return events != null;
	}
}
