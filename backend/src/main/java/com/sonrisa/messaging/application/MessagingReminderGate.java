package com.sonrisa.messaging.application;

import org.springframework.stereotype.Component;

import com.sonrisa.agenda.application.ExternalReminderGate;
import com.sonrisa.messaging.persistence.MessagingRepository;

/** The agenda's simulated reminder steps aside while the WhatsApp reminders (notifications + reminders + lead time) are on. */
@Component
class MessagingReminderGate implements ExternalReminderGate {

	private final MessagingRepository repository;

	MessagingReminderGate(MessagingRepository repository) {
		this.repository = repository;
	}

	@Override
	public boolean active() {
		return repository.settings().remindersActive();
	}
}
