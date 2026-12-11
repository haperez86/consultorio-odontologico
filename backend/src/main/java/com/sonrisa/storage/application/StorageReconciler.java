package com.sonrisa.storage.application;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.storage.domain.StoragePort;
import com.sonrisa.storage.domain.StoragePort.StoredObject;
import com.sonrisa.storage.persistence.StoredFileRepository;
import com.sonrisa.storage.persistence.StoredFileRepository.KeyAndSize;

/**
 * Compares the files on disk with the {@code stored_file} rows. Detection only by default: it never deletes.
 * With {@code sonrisa.storage.orphan-action=quarantine} old orphan files are moved (not removed) to the
 * quarantine directory. A file with a row, a recent file (it may still be being written) and temporary files
 * are never touched. Only counters are audited.
 */
@Service
public class StorageReconciler {

	private static final Logger log = LoggerFactory.getLogger(StorageReconciler.class);

	/** Outcome of one run; counters only. */
	public record Report(int orphansFound, int orphansQuarantined, int recentSkipped, int missingFiles,
			int sizeMismatches) {
	}

	private final StoragePort storage;
	private final StoredFileRepository repository;
	private final AuditService audit;
	private final Clock clock;
	private final Duration grace;
	private final boolean quarantine;
	private final TransactionTemplate tx;
	private final AtomicBoolean running = new AtomicBoolean();

	StorageReconciler(StoragePort storage, StoredFileRepository repository, AuditService audit,
			PlatformTransactionManager transactionManager, SonrisaProperties properties, Clock clock) {
		this.storage = storage;
		this.repository = repository;
		this.audit = audit;
		this.clock = clock;
		this.grace = properties.storage().orphanGrace();
		this.quarantine = properties.storage().quarantineOrphans();
		this.tx = new TransactionTemplate(transactionManager);
	}

	/** Runs one reconciliation. Overlapping runs are skipped (returns an empty report). */
	public Report reconcile() {
		if (!running.compareAndSet(false, true)) {
			log.warn("Storage reconciliation skipped: another run is in progress");
			return new Report(0, 0, 0, 0, 0);
		}
		try {
			return run();
		}
		finally {
			running.set(false);
		}
	}

	private Report run() {
		int missing = 0;
		int mismatched = 0;
		Set<UUID> known = new HashSet<>();
		try {
			for (KeyAndSize row : repository.findAllKeys()) {
				known.add(row.storageKey());
				if (row.deleted()) {
					continue;
				}
				var size = storage.sizeOf(row.storageKey());
				if (size.isEmpty()) {
					missing++;
					log.warn("Stored file bytes are missing on disk (storage key {})", row.storageKey());
				}
				else if (size.get() != row.sizeBytes()) {
					mismatched++;
					log.warn("Stored file size differs from its record (storage key {})", row.storageKey());
				}
			}

			int orphans = 0;
			int quarantined = 0;
			int recent = 0;
			Instant threshold = clock.instant().minus(grace);
			for (StoredObject object : storage.list()) {
				if (known.contains(object.key())) {
					continue;
				}
				if (object.lastModified().isAfter(threshold)) {
					recent++;
					continue;
				}
				// A row may have been committed after the snapshot above: never move a file that has one.
				if (repository.existsByStorageKey(object.key())) {
					continue;
				}
				orphans++;
				log.warn("Orphan file on disk without a record (storage key {})", object.key());
				if (quarantine && storage.quarantine(object.key())) {
					quarantined++;
					log.warn("Orphan file moved to quarantine (storage key {})", object.key());
				}
			}

			Report report = new Report(orphans, quarantined, recent, missing, mismatched);
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("orphansFound", report.orphansFound());
			details.put("orphansQuarantined", report.orphansQuarantined());
			details.put("recentSkipped", report.recentSkipped());
			details.put("missingFiles", report.missingFiles());
			details.put("sizeMismatches", report.sizeMismatches());
			details.put("mode", quarantine ? "quarantine" : "detect");
			tx.executeWithoutResult(status -> audit.record(AuditEventType.STORAGE_RECONCILED, AuditOutcome.SUCCESS,
					null, null, null, details));
			return report;
		}
		catch (IOException ex) {
			throw new java.io.UncheckedIOException("Storage reconciliation failed", ex);
		}
	}
}
