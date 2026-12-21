package com.sonrisa.messaging.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import com.sonrisa.shared.web.ApiException;

/** Periodic dispatch of the outbox. OFF by default ({@code sonrisa.messaging.enabled=false}). */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "sonrisa.messaging.enabled", havingValue = "true")
class MessagingJob {

	private static final Logger log = LoggerFactory.getLogger(MessagingJob.class);

	private final OutboxDispatcher dispatcher;
	private final ConfirmationScheduler scheduler;

	MessagingJob(OutboxDispatcher dispatcher, ConfirmationScheduler scheduler) {
		this.dispatcher = dispatcher;
		this.scheduler = scheduler;
	}

	@Scheduled(fixedDelayString = "${sonrisa.messaging.interval:PT1M}")
	void run() {
		try {
			ConfirmationScheduler.Result planned = scheduler.run();
			if (planned.reminders() + planned.followups() + planned.expired() > 0) {
				log.info("Confirmation scheduler: {} reminders, {} additional, {} expired", planned.reminders(),
						planned.followups(), planned.expired());
			}
		}
		catch (RuntimeException ex) {
			log.error("Confirmation scheduler failed", ex);
		}
		try {
			OutboxDispatcher.Result result = dispatcher.processDue();
			if (result.processed() > 0) {
				log.info("Messaging outbox: {} processed ({} sent, {} failed, {} blocked, {} retried)", result.processed(),
						result.sent(), result.failed(), result.blocked(), result.retried());
			}
		}
		catch (ApiException ex) {
			log.warn("Messaging outbox not processed: {}", ex.getMessage());
		}
		catch (RuntimeException ex) {
			log.error("Messaging outbox failed", ex);
		}
	}
}
