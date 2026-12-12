package com.sonrisa.agenda.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import com.sonrisa.shared.web.ApiException;

/**
 * Processes due reminders with the same simulation as the endpoint (nothing is sent). Disabled by default: it only
 * exists when {@code sonrisa.agenda.reminder-simulation-enabled=true}.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "sonrisa.agenda.reminder-simulation-enabled", havingValue = "true")
class ReminderSimulationJob {

	private static final Logger log = LoggerFactory.getLogger(ReminderSimulationJob.class);
	private static final int BATCH = 100;

	private final ReminderService reminders;

	ReminderSimulationJob(ReminderService reminders) {
		this.reminders = reminders;
	}

	@Scheduled(fixedDelayString = "${sonrisa.agenda.reminder-simulation-interval:PT5M}")
	void run() {
		int processed = 0;
		for (var id : reminders.dueAppointmentIds(BATCH)) {
			try {
				reminders.simulateAsSystem(id);
				processed++;
			}
			catch (ApiException ex) {
				log.warn("Reminder simulation skipped for appointment {}: {}", id, ex.getMessage());
			}
			catch (RuntimeException ex) {
				log.error("Reminder simulation failed for appointment {}", id, ex);
			}
		}
		if (processed > 0) {
			log.info("Simulated {} due reminders", processed);
		}
	}
}
