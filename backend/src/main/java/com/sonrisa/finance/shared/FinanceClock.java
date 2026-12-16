package com.sonrisa.finance.shared;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;

import org.springframework.stereotype.Component;

import com.sonrisa.clinic.application.ClinicService;

/** Instants are UTC; calendar dates (tariff validity) follow the clinic time zone (S14, RF-135). */
@Component
public class FinanceClock {

	private final Clock clock;
	private final ClinicService clinic;

	FinanceClock(Clock clock, ClinicService clinic) {
		this.clock = clock;
		this.clinic = clinic;
	}

	public LocalDate today() {
		return LocalDate.now(clock.withZone(clinic.zone()));
	}

	public java.time.ZoneId zone() {
		return clinic.zone();
	}

	public Instant now() {
		return clock.instant();
	}
}
