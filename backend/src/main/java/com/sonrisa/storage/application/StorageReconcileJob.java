package com.sonrisa.storage.application;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Scheduled reconciliation; only exists when {@code sonrisa.storage.reconcile-enabled=true}. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "sonrisa.storage.reconcile-enabled", havingValue = "true")
class StorageReconcileJob {

	private static final Logger log = LoggerFactory.getLogger(StorageReconcileJob.class);

	private final StorageReconciler reconciler;

	StorageReconcileJob(StorageReconciler reconciler) {
		this.reconciler = reconciler;
	}

	@Scheduled(cron = "${sonrisa.storage.reconcile-cron:0 30 3 * * *}")
	void run() {
		try {
			StorageReconciler.Report report = reconciler.reconcile();
			log.info("Storage reconciliation finished: {}", report);
		}
		catch (RuntimeException ex) {
			log.error("Storage reconciliation failed", ex);
		}
	}
}
