package com.sonrisa.storage.application;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.NoSuchFileException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.storage.application.FileRejectedException.Reason;
import com.sonrisa.storage.domain.AllowedType;
import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.FileNames;
import com.sonrisa.storage.domain.StoragePort;
import com.sonrisa.storage.domain.StoredFile;
import com.sonrisa.storage.persistence.StoredFileRepository;

/**
 * Public interface of the storage module. Validates, stores, and serves private files; every read verifies
 * the SHA-256 recorded at upload time. Audit details never contain file bytes or the original name.
 */
@Service
public class FileService {

	public static final String READ_PERMISSION = "file:read";
	public static final String WRITE_PERMISSION = "file:write";

	private static final Logger log = LoggerFactory.getLogger(FileService.class);

	private final StoragePort storage;
	private final StoredFileRepository repository;
	private final AuditService audit;
	private final Clock clock;
	private final long maxBytes;
	private final TransactionTemplate tx;
	private final TransactionTemplate independentTx;

	FileService(StoragePort storage, StoredFileRepository repository, AuditService audit,
			PlatformTransactionManager transactionManager, SonrisaProperties properties, Clock clock) {
		this.storage = storage;
		this.repository = repository;
		this.audit = audit;
		this.clock = clock;
		this.maxBytes = properties.storage().maxSize().toBytes();
		this.tx = new TransactionTemplate(transactionManager);
		this.independentTx = new TransactionTemplate(transactionManager);
		this.independentTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	public StoredFile store(SonrisaUserDetails actor, String originalName, FileCategory category,
			InputStream content) {
		return store(actor, originalName, null, category, content);
	}

	/**
	 * Stores a file. {@code declaredContentType} (nullable) is what the client claims; it must match the type
	 * detected from the real bytes, as must the name's extension.
	 */
	public StoredFile store(SonrisaUserDetails actor, String originalName, String declaredContentType,
			FileCategory category, InputStream content) {
		return store(actor, originalName, declaredContentType, category, content, WRITE_PERMISSION);
	}

	/**
	 * Same as above for another module that owns its files (for example template originals): the caller names the
	 * permission its own endpoint requires instead of the general {@code file:write}.
	 */
	public StoredFile store(SonrisaUserDetails actor, String originalName, String declaredContentType,
			FileCategory category, InputStream content, String requiredPermission) {
		requirePermission(actor, requiredPermission);
		if (category == null || content == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La solicitud no es vÃ¡lida.");
		}
		String name = FileNames.sanitize(originalName);
		UUID id = UUID.randomUUID();
		UUID key = UUID.randomUUID();
		MeasuredInputStream measured = null;
		try {
			byte[] header = content.readNBytes(AllowedType.SIGNATURE_LENGTH);
			if (header.length == 0) {
				throw new FileRejectedException(Reason.EMPTY_FILE);
			}
			// A ZIP-based package is only meaningful as a template original; no other category may hold one.
			AllowedType type = AllowedType.detect(header)
					.or(() -> category == FileCategory.CONSENT_TEMPLATE ? AllowedType.detectPackage(header) : Optional.empty())
					.orElseThrow(() -> new FileRejectedException(Reason.TYPE_NOT_ALLOWED));
			checkDeclaredType(type, declaredContentType, name);

			measured = new MeasuredInputStream(new SequenceInputStream(new ByteArrayInputStream(header), content),
					newDigest(), maxBytes);
			storage.write(key, measured);

			StoredFile file = new StoredFile(id, key, name, type.contentType(), measured.count(), measured.sha256Hex(),
					category, actor.id(), clock.instant(), null);
			tx.executeWithoutResult(status -> {
				// Registered before the insert so any failure or rollback also removes the bytes.
				deleteBytesUnlessCommitted(key);
				repository.insert(file);
				audit.record(AuditEventType.FILE_STORED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
						details(file));
			});
			return file;
		}
		catch (FileRejectedException ex) {
			auditRejected(actor, category, ex.reason(), measured == null ? null : measured.count());
			throw ex;
		}
		catch (IOException ex) {
			log.error("Could not store a file (key {})", key, ex);
			throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
					"No fue posible almacenar el archivo. Intente de nuevo mÃ¡s tarde.");
		}
	}

	public StoredFile metadata(SonrisaUserDetails actor, UUID id) {
		return findReadableById(actor, id);
	}

	/**
	 * Opens the file once and verifies size and SHA-256 by streaming it (no full copy in memory); throws when
	 * it is missing, deleted, or altered on disk, before any byte is sent. The caller must close the result.
	 * The successful {@code FILE_DOWNLOADED} audit is recorded when streaming finishes and the hash is confirmed.
	 */
	public VerifiedDownload open(SonrisaUserDetails actor, UUID id) {
		return open(actor, findReadableById(actor, id));
	}

	/**
	 * Same as {@link #open(SonrisaUserDetails, UUID)} for a module that guards its own files with its own permission. The
	 * caller must take the id from the resource it has already authorized, never from the request.
	 */
	public VerifiedDownload open(SonrisaUserDetails actor, UUID id, String requiredPermission) {
		requirePermission(actor, requiredPermission);
		return open(actor, find(id));
	}

	private VerifiedDownload open(SonrisaUserDetails actor, StoredFile file) {
		SeekableByteChannel channel = null;
		String problem;
		try {
			channel = storage.openChannel(file.storageKey());
			problem = VerifiedDownload.check(channel, file);
			if (problem == null) {
				channel.position(0);
				return new VerifiedDownload(file, channel,
						() -> tx.executeWithoutResult(status -> audit.record(AuditEventType.FILE_DOWNLOADED,
								AuditOutcome.SUCCESS, actor.id(), actor.username(), null, details(file))),
						streamProblem -> auditDownloadFailure(actor, file, streamProblem));
			}
		}
		catch (NoSuchFileException ex) {
			problem = "MISSING_BYTES";
		}
		catch (IOException ex) {
			problem = "UNREADABLE";
		}
		closeQuietly(channel);
		auditDownloadFailure(actor, file, problem);
		throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
				"No fue posible entregar el archivo: falló la verificación de integridad.");
	}

	private void auditDownloadFailure(SonrisaUserDetails actor, StoredFile file, String problem) {
		log.error("Integrity check failed for stored file {}: {}", file.id(), problem);
		Map<String, Object> details = details(file);
		details.put("problem", problem);
		independentTx.executeWithoutResult(status -> audit.record(AuditEventType.FILE_DOWNLOADED,
				AuditOutcome.FAILURE, actor.id(), actor.username(), null, details));
	}

	private static void closeQuietly(SeekableByteChannel channel) {
		if (channel != null) {
			try {
				channel.close();
			}
			catch (IOException ex) {
				log.debug("Could not close a storage channel", ex);
			}
		}
	}

	private StoredFile find(UUID id) {
		return repository.findById(id).filter(file -> !file.isDeleted()).orElseThrow(FileService::notFound);
	}

	/** Access by bare id: a file that belongs to a clinical document answers like an unknown one, and the attempt is audited. */
	private StoredFile findReadableById(SonrisaUserDetails actor, UUID id) {
		requirePermission(actor, READ_PERMISSION);
		StoredFile file = find(id);
		if (!file.category().readableById()) {
			Map<String, Object> details = details(file);
			details.put("problem", "CATEGORY_NOT_ALLOWED");
			independentTx.executeWithoutResult(status -> audit.record(AuditEventType.FILE_DOWNLOADED,
					AuditOutcome.FAILURE, actor.id(), actor.username(), null, details));
			throw notFound();
		}
		return file;
	}

	private static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "El archivo no existe.");
	}

	private static void requirePermission(SonrisaUserDetails actor, String permission) {
		if (actor == null || !actor.permissions().contains(permission)) {
			throw new AccessDeniedException("Missing permission " + permission);
		}
	}

	private static void checkDeclaredType(AllowedType detected, String declared, String name) {
		if (declared != null && !declared.isBlank()) {
			String normalized = declared.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
			if (!normalized.equals(detected.contentType())) {
				throw new FileRejectedException(Reason.TYPE_MISMATCH);
			}
		}
		String extension = FileNames.extension(name);
		if (!extension.isEmpty() && !detected.acceptsExtension(extension)) {
			throw new FileRejectedException(Reason.TYPE_MISMATCH);
		}
	}

	private void auditRejected(SonrisaUserDetails actor, FileCategory category, Reason reason, Long size) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("reason", reason.name());
		details.put("category", category.name());
		if (size != null) {
			details.put("bytesRead", size);
		}
		independentTx.executeWithoutResult(status -> audit.record(AuditEventType.FILE_REJECTED,
				AuditOutcome.FAILURE, actor.id(), actor.username(), null, details));
	}

	private void deleteBytesUnlessCommitted(UUID key) {
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCompletion(int status) {
				if (status == STATUS_ROLLED_BACK) {
					try {
						storage.delete(key);
					}
					catch (IOException ex) {
						log.error("Could not remove orphaned bytes for key {}", key, ex);
					}
				}
			}
		});
	}

	private static Map<String, Object> details(StoredFile file) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("fileId", file.id());
		details.put("category", file.category().name());
		details.put("sizeBytes", file.sizeBytes());
		details.put("sha256", file.sha256());
		return details;
	}

	private static MessageDigest newDigest() {
		try {
			return MessageDigest.getInstance("SHA-256");
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}
}
