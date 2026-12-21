package com.sonrisa.messaging.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.sonrisa.agenda.application.ConfirmationService;
import com.sonrisa.agenda.persistence.ConfirmationRepository.Candidate;
import com.sonrisa.messaging.domain.MessagingSettings;
import com.sonrisa.messaging.domain.MessagingSettings.NoResponseAction;
import com.sonrisa.messaging.persistence.MessagingRepository;

/**
 * Plans the automatic reminders through the outbox: the first reminder (which asks the patient to confirm), the optional
 * additional one, and the expiry of requests nobody answered. It only queues messages; the dispatcher sends them, and only
 * if real sending was enabled on purpose. Everything here is off by default: it needs notifications on, reminders on and a
 * lead time, and the job that calls it only exists when {@code sonrisa.messaging.enabled=true}.
 */
@Service
public class ConfirmationScheduler {

	private static final Logger log = LoggerFactory.getLogger(ConfirmationScheduler.class);
	private static final int BATCH = 100;

	public record Result(int reminders, int followups, int expired) {
	}

	private final MessagingRepository repository;
	private final MessagingService messaging;
	private final ConfirmationService confirmations;
	private final Clock clock;

	ConfirmationScheduler(MessagingRepository repository, MessagingService messaging, ConfirmationService confirmations,
			Clock clock) {
		this.repository = repository;
		this.messaging = messaging;
		this.confirmations = confirmations;
		this.clock = clock;
	}

	public Result run() {
		return run(Instant.now(clock));
	}

	public Result run(Instant now) {
		MessagingSettings settings = repository.settings();
		int expired = settings.noResponseAction() == NoResponseAction.MARK_EXPIRED ? confirmations.expireDue(now) : 0;
		if (!settings.remindersActive()) {
			return new Result(0, 0, expired);
		}
		int reminders = queue(confirmations.dueFirstReminders(now, settings.reminderLeadMinutes(), BATCH), false, now);
		int followups = settings.reminderFollowupLeadMinutes() == null ? 0
				: queue(confirmations.dueFollowups(now, settings.reminderFollowupLeadMinutes(), BATCH), true, now);
		return new Result(reminders, followups, expired);
	}

	private int queue(List<Candidate> due, boolean followup, Instant now) {
		int queued = 0;
		for (Candidate c : due) {
			try {
				if (messaging.enqueueReminder(c.appointmentId(), c.patientId(), c.startsAt(), followup, now).isPresent()) {
					queued++;
				}
			}
			catch (RuntimeException ex) {
				// One appointment must not stop the others; the next run tries again (the queue is idempotent).
				log.error("Could not queue the reminder of appointment {}", c.appointmentId(), ex);
			}
		}
		return queued;
	}
}
