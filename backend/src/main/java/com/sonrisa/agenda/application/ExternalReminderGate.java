package com.sonrisa.agenda.application;

/**
 * Tells the agenda whether reminders are being handled by the real messaging flow. While it is, the old reminder simulation
 * (appointment_reminder) steps aside so one appointment never gets two reminders. Implemented by the messaging module.
 */
public interface ExternalReminderGate {

	boolean active();
}
