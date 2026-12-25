package com.sonrisa.messaging.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.agenda.application.ConfirmationService;
import com.sonrisa.messaging.persistence.MessagingRepository;

/**
 * Keeps the confirmation request in step with the delivery of its messages: a request none of whose messages could be
 * delivered is SIN_CONTACTO, and it opens again if the clinic retries the failed message by hand or Meta reports a delivery later.
 */
@Component
class ConfirmationMessaging {

	private final MessagingRepository repository;
	private final ConfirmationService confirmations;

	ConfirmationMessaging(MessagingRepository repository, ConfirmationService confirmations) {
		this.repository = repository;
		this.confirmations = confirmations;
	}

	/** The message was blocked or failed for good. Does nothing for messages without a request or whose request has another live message. */
	@Transactional(propagation = Propagation.REQUIRED)
	void messageUnreachable(UUID messageId, String reason, Instant now) {
		Optional<UUID> confirmationId = repository.confirmationIdOf(messageId);
		// Locked before looking at the other messages: two failures reported at once must not each see the other as still alive.
		confirmationId.ifPresent(confirmations::lock);
		if (confirmationId.isPresent() && !repository.hasOtherLiveMessage(confirmationId.get(), messageId)) {
			confirmations.markNoContact(confirmationId.get(), reason == null ? "NO_ENVIADO" : reason, now);
		}
	}

	/** The message was queued again by hand, or Meta reported its delivery after a failure. */
	@Transactional(propagation = Propagation.REQUIRED)
	void messageReachable(UUID messageId, Instant now) {
		repository.confirmationIdOf(messageId).ifPresent(id -> confirmations.reopen(id, now));
	}
}
