package com.sonrisa.storage.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.storage.StorageRootInitializer;
import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.StoragePort;
import com.sonrisa.storage.domain.StoredFile;
import com.sonrisa.storage.persistence.StoredFileRepository;
import com.sonrisa.support.AbstractIntegrationTest;

@ContextConfiguration(initializers = StorageRootInitializer.class)
@TestPropertySource(properties = "sonrisa.storage.orphan-grace=24h")
class StorageReconcilerIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private FileService files;
	@Autowired
	private StoragePort storage;
	@Autowired
	private StoredFileRepository repository;
	@Autowired
	private AuditService audit;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private SonrisaProperties properties;
	@Autowired
	private StorageReconciler detectOnly;

	private Path root() {
		return Path.of(properties.storage().root()).toAbsolutePath().normalize();
	}

	private Path pathOf(UUID key) {
		return root().resolve(key.toString().substring(0, 2)).resolve(key.toString());
	}

	private StorageReconciler quarantining() {
		SonrisaProperties.Storage current = properties.storage();
		SonrisaProperties.Storage changed = new SonrisaProperties.Storage(current.root(), current.maxSize(),
				current.orphanGrace(), "quarantine", false, current.reconcileCron());
		return new StorageReconciler(storage, repository, audit, transactionManager,
				new SonrisaProperties(null, null, null, changed), Clock.systemUTC());
	}

	private SonrisaUserDetails admin() {
		String email = createUser("ADMIN");
		UUID id = jdbc.sql("SELECT id FROM app_user WHERE email = :e").param("e", email).query(UUID.class).single();
		return new SonrisaUserDetails(id, email, "Usuario de prueba", null, true, false, Set.of("ADMIN"),
				Set.of("file:read", "file:write"));
	}

	private StoredFile validFile() {
		byte[] data = "%PDF-1.7\nsynthetic".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
		return files.store(admin(), "v.pdf", FileCategory.DOCUMENT, new ByteArrayInputStream(data));
	}

	/** Writes a file with no row, aged by {@code age}. */
	private UUID orphan(Duration age) throws IOException {
		UUID key = UUID.randomUUID();
		storage.write(key, new ByteArrayInputStream("orphan bytes".getBytes()));
		Files.setLastModifiedTime(pathOf(key), FileTime.from(Instant.now().minus(age)));
		return key;
	}

	private long reconciledEvents() {
		return jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = 'STORAGE_RECONCILED'")
				.query(Long.class).single();
	}

	@Test
	void detectionReportsOldOrphansButNeverTouchesAnything() throws Exception {
		UUID old = orphan(Duration.ofDays(3));
		UUID recent = orphan(Duration.ofMinutes(5));
		StoredFile valid = validFile();
		Files.setLastModifiedTime(pathOf(valid.storageKey()), FileTime.from(Instant.now().minus(Duration.ofDays(30))));
		long events = reconciledEvents();

		StorageReconciler.Report report = detectOnly.reconcile();

		assertThat(report.orphansFound()).isGreaterThanOrEqualTo(1);
		assertThat(report.orphansQuarantined()).isZero();
		assertThat(report.recentSkipped()).isGreaterThanOrEqualTo(1);
		assertThat(pathOf(old)).exists();
		assertThat(pathOf(recent)).exists();
		assertThat(pathOf(valid.storageKey())).exists();
		assertThat(root().resolve(".quarantine/" + old)).doesNotExist();
		assertThat(reconciledEvents()).isEqualTo(events + 1);
		String details = jdbc.sql("SELECT details::text FROM audit_event WHERE event_type = 'STORAGE_RECONCILED' "
				+ "ORDER BY occurred_at DESC LIMIT 1").query(String.class).single();
		assertThat(details).contains("orphansFound", "missingFiles", "sizeMismatches").doesNotContain(old.toString());
	}

	@Test
	void reportsRowsWhoseFileIsMissingOrWhoseSizeDiffers() throws Exception {
		StoredFile missing = validFile();
		Files.delete(pathOf(missing.storageKey()));
		StoredFile resized = validFile();
		Files.write(pathOf(resized.storageKey()), "%PDF-1.7\nshorter".getBytes());
		StoredFile deleted = validFile();
		Files.delete(pathOf(deleted.storageKey()));
		jdbc.sql("UPDATE stored_file SET deleted_at = now() WHERE id = :id").param("id", deleted.id()).update();

		StorageReconciler.Report before = detectOnly.reconcile();
		Files.delete(pathOf(resized.storageKey()));
		StorageReconciler.Report after = detectOnly.reconcile();

		assertThat(before.missingFiles()).isEqualTo(1);
		assertThat(before.sizeMismatches()).isEqualTo(1);
		// The deleted row is not reported; the formerly resized file now counts as missing.
		assertThat(after.missingFiles()).isEqualTo(2);
		assertThat(after.sizeMismatches()).isZero();
	}

	@Test
	void quarantineMovesOnlyOldOrphansKeepingTheirNameAndIsIdempotent() throws Exception {
		StorageReconciler quarantining = quarantining();
		UUID old = orphan(Duration.ofDays(3));
		UUID recent = orphan(Duration.ofHours(1));
		StoredFile valid = validFile();
		Files.setLastModifiedTime(pathOf(valid.storageKey()), FileTime.from(Instant.now().minus(Duration.ofDays(30))));
		Path stray = root().resolve(".tmp").resolve("upload-stale.part");
		Files.writeString(stray, "partial");
		Files.setLastModifiedTime(stray, FileTime.from(Instant.now().minus(Duration.ofDays(30))));
		byte[] oldBytes = Files.readAllBytes(pathOf(old));

		StorageReconciler.Report first = quarantining.reconcile();

		assertThat(first.orphansQuarantined()).isGreaterThanOrEqualTo(1);
		assertThat(pathOf(old)).doesNotExist();
		Path moved = root().resolve(".quarantine").resolve(old.toString());
		assertThat(moved).exists();
		assertThat(Files.readAllBytes(moved)).isEqualTo(oldBytes);
		assertThat(pathOf(recent)).exists();
		assertThat(pathOf(valid.storageKey())).exists();
		assertThat(stray).exists();
		assertThat(root().resolve(".quarantine").resolve(valid.storageKey().toString())).doesNotExist();

		StorageReconciler.Report second = quarantining.reconcile();

		assertThat(second.orphansFound()).isZero();
		assertThat(second.orphansQuarantined()).isZero();
		assertThat(moved).exists();
		assertThat(pathOf(valid.storageKey())).exists();
	}

	@Test
	void anOrphanWhoseRowAppearsMeanwhileIsNotMovedAndListingIgnoresLinksAndForeignNames() throws Exception {
		StorageReconciler quarantining = quarantining();
		Path shard = root().resolve("ab");
		Files.createDirectories(shard);
		Files.writeString(shard.resolve("not-a-uuid"), "x");
		Path outside = Files.createTempFile("sonrisa-outside-", ".bin");
		try {
			UUID linkKey = UUID.fromString("ab000000-0000-4000-8000-000000000001");
			try {
				Files.createSymbolicLink(shard.resolve(linkKey.toString()), outside);
			}
			catch (IOException | UnsupportedOperationException ex) {
				// Symbolic links unavailable on this system: the rest of the checks still apply.
			}

			quarantining.reconcile();

			assertThat(shard.resolve("not-a-uuid")).exists();
			assertThat(outside).exists();
			assertThat(root().resolve(".quarantine").resolve(linkKey.toString())).doesNotExist();
			assertThat(storage.list()).noneMatch(object -> object.key().equals(linkKey));
		}
		finally {
			Files.deleteIfExists(shard.resolve("ab000000-0000-4000-8000-000000000001"));
			Files.deleteIfExists(shard.resolve("not-a-uuid"));
			Files.deleteIfExists(outside);
		}
	}
}
