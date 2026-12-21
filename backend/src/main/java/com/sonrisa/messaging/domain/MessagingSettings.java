package com.sonrisa.messaging.domain;

import java.time.Duration;
import java.time.LocalTime;

/**
 * Clinic preferences. Everything is off / empty until the clinic decides; no value is invented.
 *
 * <p>{@code reminderLeadMinutes} is how long before the appointment the first reminder goes out (which also asks the patient to
 * confirm); {@code reminderFollowupLeadMinutes} optionally adds one more reminder later; {@code confirmationWindowMinutes} is the
 * time the patient has to answer; {@code noResponseAction} says what happens when the deadline passes without an answer.
 */
public record MessagingSettings(boolean notificationsEnabled, boolean notifyOnCreate, boolean notifyOnCancel,
		boolean notifyOnReschedule, boolean remindersEnabled, Integer reminderLeadMinutes, LocalTime sendWindowStart,
		LocalTime sendWindowEnd, SimulationOutcome simulationOutcome, Integer reminderFollowupLeadMinutes,
		Integer confirmationWindowMinutes, NoResponseAction noResponseAction) {

	public enum SimulationOutcome {
		DELIVER, FAIL_TRANSIENT, FAIL_PERMANENT
	}

	/**
	 * What the clinic wants when the patient does not answer in time. Either way the appointment is left untouched and a missing
	 * answer is never a confirmation.
	 */
	public enum NoResponseAction {
		/** The request becomes VENCIDA at its deadline and later answers are refused. */
		MARK_EXPIRED,
		/** The request stays PENDIENTE (shown as "sin respuesta") and an answer is accepted until the appointment starts. */
		KEEP_PENDING
	}

	public boolean allows(MessageKind kind) {
		return notificationsEnabled && switch (kind) {
			case CREATED_NOTICE -> notifyOnCreate;
			case CANCELLED_NOTICE -> notifyOnCancel;
			case RESCHEDULED_NOTICE -> notifyOnReschedule;
			case REMINDER -> remindersEnabled;
		};
	}

	/** Whether the automatic reminder (with its confirmation buttons) is switched on and has a lead time. */
	public boolean remindersActive() {
		return notificationsEnabled && remindersEnabled && reminderLeadMinutes != null;
	}

	public Duration confirmationWindow() {
		return confirmationWindowMinutes == null ? null : Duration.ofMinutes(confirmationWindowMinutes);
	}
}
