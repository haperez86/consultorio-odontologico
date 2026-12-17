package com.sonrisa.messaging.domain;

import java.time.LocalTime;

/** Clinic preferences. Everything is off / empty until the clinic decides; no value is invented. */
public record MessagingSettings(boolean notificationsEnabled, boolean notifyOnCreate, boolean notifyOnCancel,
		boolean notifyOnReschedule, boolean remindersEnabled, Integer reminderLeadMinutes, LocalTime sendWindowStart,
		LocalTime sendWindowEnd, SimulationOutcome simulationOutcome) {

	public enum SimulationOutcome {
		DELIVER, FAIL_TRANSIENT, FAIL_PERMANENT
	}

	public boolean allows(MessageKind kind) {
		return notificationsEnabled && switch (kind) {
			case CREATED_NOTICE -> notifyOnCreate;
			case CANCELLED_NOTICE -> notifyOnCancel;
			case RESCHEDULED_NOTICE -> notifyOnReschedule;
			case REMINDER -> remindersEnabled;
		};
	}
}
