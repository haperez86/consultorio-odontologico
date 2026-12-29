package com.sonrisa.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MvcResult;

import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.storage.application.FileRejectedException;
import com.sonrisa.storage.application.FileRejectedException.Reason;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.application.VerifiedDownload;
import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.StoredFile;
import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

@ContextConfiguration(initializers = StorageRootInitializer.class)
class FileStorageIntegrationTest extends AbstractIntegrationTest {

	@Autowired
	private FileService files;
	@Autowired
	private SonrisaProperties properties;

	// ---- synthetic content -------------------------------------------------------------------------------------

	private static byte[] withPrefix(byte[] prefix, int total, long seed) {
		byte[] data = new byte[Math.max(total, prefix.length)];
		new Random(seed).nextBytes(data);
		System.arraycopy(prefix, 0, data, 0, prefix.length);
		return data;
	}

	private static byte[] pdf() {
		return withPrefix("%PDF-1.7\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 600, 1);
	}

	private static byte[] png() {
		return withPrefix(new byte[] { (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A }, 400, 2);
	}

	private static byte[] jpeg() {
		return withPrefix(new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0 }, 300, 3);
	}

	private static InputStream stream(byte[] data) {
		return new ByteArrayInputStream(data);
	}

	private static String sha256(byte[] data) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
	}

	// ---- actors ------------------------------------------------------------------------------------------------

	private SonrisaUserDetails actorWith(String... permissions) {
		String email = createUser("ADMIN");
		UUID id = jdbc.sql("SELECT id FROM app_user WHERE email = :e").param("e", email).query(UUID.class).single();
		return new SonrisaUserDetails(id, email, "Usuario de prueba", null, true, false, Set.of("ADMIN"),
				Set.of(permissions));
	}

	private SonrisaUserDetails admin() {
		return actorWith("file:read", "file:write");
	}

	private Path root() {
		return Path.of(properties.storage().root());
	}

	private List<Path> filesOnDisk() throws IOException {
		try (Stream<Path> walk = Files.walk(root())) {
			return walk.filter(Files::isRegularFile).toList();
		}
	}

	private Path pathOf(StoredFile file) {
		String key = file.storageKey().toString();
		return root().toAbsolutePath().normalize().resolve(key.substring(0, 2)).resolve(key);
	}

	private long audit(String type, String outcome, SonrisaUserDetails actor) {
		return jdbc.sql("SELECT count(*) FROM audit_event WHERE event_type = :t AND outcome = :o AND actor_email = :e")
				.param("t", type).param("o", outcome).param("e", actor.username()).query(Long.class).single();
	}

	private String auditDetails(String type, SonrisaUserDetails actor) {
		return jdbc.sql("SELECT string_agg(CAST(details AS text), ' ') FROM audit_event "
				+ "WHERE event_type = :t AND actor_email = :e").param("t", type).param("e", actor.username())
				.query(String.class).single();
	}

	private FileRejectedException rejection(SonrisaUserDetails actor, String name, String declared, byte[] data) {
		try {
			files.store(actor, name, declared, FileCategory.DOCUMENT, stream(data));
		}
		catch (FileRejectedException ex) {
			return ex;
		}
		throw new AssertionError("expected a rejection");
	}

	// ---- storing -----------------------------------------------------------------------------------------------

	@Test
	void storesValidFilesWithMatchingHashMetadataAndRandomDiskName() throws Exception {
		SonrisaUserDetails actor = admin();
		byte[] data = pdf();

		StoredFile stored = files.store(actor, "Consent scan.pdf", "application/pdf", FileCategory.DOCUMENT, stream(data));

		assertThat(stored.sha256()).isEqualTo(sha256(data));
		assertThat(stored.sizeBytes()).isEqualTo(data.length);
		assertThat(stored.contentType()).isEqualTo("application/pdf");
		assertThat(stored.storageKey()).isNotEqualTo(stored.id());
		assertThat(jdbc.sql("SELECT sha256 FROM stored_file WHERE id = :id").param("id", stored.id())
				.query(String.class).single()).isEqualTo(sha256(data));
		Path onDisk = pathOf(stored);
		assertThat(onDisk).exists();
		assertThat(onDisk.getFileName().toString()).doesNotContain(".").doesNotContain("Consent");
		assertThat(Files.readAllBytes(onDisk)).isEqualTo(data);
		assertThat(audit("FILE_STORED", "SUCCESS", actor)).isEqualTo(1);
		assertThat(auditDetails("FILE_STORED", actor)).contains(sha256(data), "DOCUMENT").doesNotContain("Consent");
	}

	@Test
	void acceptsPngAndJpegAndDetectsTheTypeFromTheBytes() throws Exception {
		SonrisaUserDetails actor = admin();

		assertThat(files.store(actor, "a.png", FileCategory.GENERAL, stream(png())).contentType())
				.isEqualTo("image/png");
		assertThat(files.store(actor, "b.JPG", "image/jpeg; charset=binary", FileCategory.GENERAL, stream(jpeg()))
				.contentType()).isEqualTo("image/jpeg");
		assertThat(files.store(actor, "no-extension", FileCategory.GENERAL, stream(pdf())).contentType())
				.isEqualTo("application/pdf");
	}

	@Test
	void rejectsAnExecutableAndTextRenamedAsPdfWithoutStoringAnything() throws Exception {
		SonrisaUserDetails actor = admin();
		int before = filesOnDisk().size();
		long rows = jdbc.sql("SELECT count(*) FROM stored_file").query(Long.class).single();
		byte[] exe = withPrefix(new byte[] { 'M', 'Z', (byte) 0x90, 0 }, 300, 4);
		byte[] text = "just some text pretending to be a document".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

		assertThat(rejection(actor, "invoice.pdf", "application/pdf", exe).reason()).isEqualTo(Reason.TYPE_NOT_ALLOWED);
		assertThat(rejection(actor, "notes.pdf", null, text).reason()).isEqualTo(Reason.TYPE_NOT_ALLOWED);

		assertThat(filesOnDisk()).hasSize(before);
		assertThat(jdbc.sql("SELECT count(*) FROM stored_file").query(Long.class).single()).isEqualTo(rows);
		assertThat(audit("FILE_REJECTED", "FAILURE", actor)).isEqualTo(2);
		assertThat(auditDetails("FILE_REJECTED", actor)).contains("TYPE_NOT_ALLOWED").doesNotContain("invoice");
	}

	@Test
	void aZipBasedPackageIsOnlyAcceptedAsATemplateOriginal() {
		SonrisaUserDetails actor = admin();
		byte[] zipLike = withPrefix(new byte[] { 'P', 'K', 3, 4 }, 300, 4);
		// Any category other than CONSENT_TEMPLATE refuses it, whatever the name says.
		assertThat(rejection(actor, "paquete.docx", null, zipLike).reason()).isEqualTo(Reason.TYPE_NOT_ALLOWED);
		assertThat(rejection(actor, "paquete.zip", null, zipLike).reason()).isEqualTo(Reason.TYPE_NOT_ALLOWED);
		assertThat(files.store(actor, "plantilla.docx", null, FileCategory.CONSENT_TEMPLATE, stream(zipLike)).contentType())
				.isEqualTo("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
		// ...and even there a non-.docx name is a mismatch.
		FileRejectedException wrongName = null;
		try {
			files.store(actor, "plantilla.zip", null, FileCategory.CONSENT_TEMPLATE, stream(zipLike));
		}
		catch (FileRejectedException ex) {
			wrongName = ex;
		}
		assertThat(wrongName).isNotNull();
		assertThat(wrongName.reason()).isEqualTo(Reason.TYPE_MISMATCH);
	}

	@Test
	void rejectsADeclaredTypeOrExtensionThatDiffersFromTheRealContent() {
		SonrisaUserDetails actor = admin();

		assertThat(rejection(actor, "x.pdf", "image/png", pdf()).reason()).isEqualTo(Reason.TYPE_MISMATCH);
		assertThat(rejection(actor, "x.pdf", null, png()).reason()).isEqualTo(Reason.TYPE_MISMATCH);
		assertThat(rejection(actor, "x.exe", null, pdf()).reason()).isEqualTo(Reason.TYPE_MISMATCH);
	}

	@Test
	void rejectsEmptyFiles() {
		assertThat(rejection(admin(), "empty.pdf", null, new byte[0]).reason()).isEqualTo(Reason.EMPTY_FILE);
	}

	@Test
	void enforcesTheSizeLimitWhileReadingAndLeavesNoBytesBehind() throws Exception {
		SonrisaUserDetails actor = admin();
		long max = properties.storage().maxSize().toBytes();
		int before = filesOnDisk().size();

		// Exactly the limit is accepted.
		byte[] exact = withPrefix("%PDF-1.7\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII), (int) max, 5);
		assertThat(files.store(actor, "exact.pdf", FileCategory.DOCUMENT, stream(exact)).sizeBytes()).isEqualTo(max);

		// One byte over is aborted mid-stream, even when the source is endless.
		InputStream endless = new InputStream() {
			private long sent;
			private final byte[] magic = "%PDF-1.7\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

			@Override
			public int read() {
				return sent < magic.length ? magic[(int) sent++] : (int) (sent++ & 0x7F);
			}
		};
		assertThatThrownBy(() -> files.store(actor, "huge.pdf", FileCategory.DOCUMENT, endless))
				.isInstanceOfSatisfying(FileRejectedException.class, ex -> assertThat(ex.reason()).isEqualTo(Reason.TOO_LARGE));

		assertThat(filesOnDisk()).hasSize(before + 1);
		assertThat(audit("FILE_REJECTED", "FAILURE", actor)).isEqualTo(1);
	}

	@Test
	void sanitizesTheOriginalNameBeforePersisting() {
		StoredFile stored = files.store(admin(), "..\\..//evil\u0000<name>.pdf", FileCategory.GENERAL, stream(pdf()));

		assertThat(stored.originalName()).isEqualTo("evilname.pdf");
		assertThat(jdbc.sql("SELECT original_name FROM stored_file WHERE id = :id").param("id", stored.id())
				.query(String.class).single()).isEqualTo("evilname.pdf");
	}

	@Test
	void leavesNoOrphanBytesWhenThePersistenceFails() throws Exception {
		SonrisaUserDetails ghost = new SonrisaUserDetails(UUID.randomUUID(), "ghost@example.test", "Fantasma", null,
				true, false, Set.of("ADMIN"), Set.of("file:read", "file:write"));
		int before = filesOnDisk().size();

		assertThatThrownBy(() -> files.store(ghost, "a.pdf", FileCategory.GENERAL, stream(pdf())))
				.isInstanceOf(DataAccessException.class);

		assertThat(filesOnDisk()).hasSize(before);
	}

	@Test
	void requiresWritePermissionToStore() {
		SonrisaUserDetails readOnly = actorWith("file:read");

		assertThatThrownBy(() -> files.store(readOnly, "a.pdf", FileCategory.GENERAL, stream(pdf())))
				.isInstanceOf(AccessDeniedException.class);
	}

	// ---- reading -----------------------------------------------------------------------------------------------

	@Test
	void opensVerifiedBytesAndAuditsTheDownload() throws Exception {
		SonrisaUserDetails actor = admin();
		byte[] data = png();
		StoredFile stored = files.store(actor, "x.png", FileCategory.GENERAL, stream(data));

		java.io.ByteArrayOutputStream sink = new java.io.ByteArrayOutputStream();
		try (VerifiedDownload opened = files.open(actor, stored.id())) {
			// Nothing is audited as delivered until the stream has been fully sent and its hash confirmed.
			assertThat(audit("FILE_DOWNLOADED", "SUCCESS", actor)).isZero();
			opened.writeTo(sink);
		}

		assertThat(sink.toByteArray()).isEqualTo(data);
		assertThat(audit("FILE_DOWNLOADED", "SUCCESS", actor)).isEqualTo(1);
		assertThat(auditDetails("FILE_DOWNLOADED", actor)).contains(sha256(data)).doesNotContain("x.png");
	}

	@Test
	void failsWithAnIntegrityErrorWhenAByteChangesOnDisk() throws Exception {
		SonrisaUserDetails actor = admin();
		StoredFile stored = files.store(actor, "x.pdf", FileCategory.GENERAL, stream(pdf()));
		byte[] tampered = Files.readAllBytes(pathOf(stored));
		tampered[tampered.length / 2] ^= 0x01;
		Files.write(pathOf(stored), tampered, StandardOpenOption.TRUNCATE_EXISTING);

		assertThatThrownBy(() -> files.open(actor, stored.id()))
				.isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.getMessage()).contains("integridad"));

		assertThat(audit("FILE_DOWNLOADED", "FAILURE", actor)).isEqualTo(1);
		assertThat(audit("FILE_DOWNLOADED", "SUCCESS", actor)).isZero();
	}

	@Test
	void failsWhenTheBytesAreMissingOrTruncated() throws Exception {
		SonrisaUserDetails actor = admin();
		StoredFile missing = files.store(actor, "m.pdf", FileCategory.GENERAL, stream(pdf()));
		Files.delete(pathOf(missing));
		StoredFile truncated = files.store(actor, "t.pdf", FileCategory.GENERAL, stream(pdf()));
		Files.write(pathOf(truncated), new byte[] { '%', 'P', 'D', 'F', '-' }, StandardOpenOption.TRUNCATE_EXISTING);

		assertThatThrownBy(() -> files.open(actor, missing.id())).isInstanceOf(ApiException.class);
		assertThatThrownBy(() -> files.open(actor, truncated.id())).isInstanceOf(ApiException.class);
		assertThat(audit("FILE_DOWNLOADED", "FAILURE", actor)).isEqualTo(2);
		assertThat(auditDetails("FILE_DOWNLOADED", actor)).contains("MISSING_BYTES", "HASH_MISMATCH");
	}

	@Test
	void downloadsAFileOfTheMaximumSizeThroughHttpWithHeadersAndContentIntact() throws Exception {
		SonrisaUserDetails owner = admin();
		long max = properties.storage().maxSize().toBytes();
		byte[] data = withPrefix("%PDF-1.7\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII), (int) max, 9);
		StoredFile stored = files.store(owner, "grande.pdf", FileCategory.GENERAL, stream(data));
		String email = createUser("ADMIN");

		byte[] body = streamed(loggedIn(email), stored.id());

		assertThat(body).hasSize((int) max);
		assertThat(sha256(body)).isEqualTo(stored.sha256());
		assertThat(auditCount("FILE_DOWNLOADED", email)).isEqualTo(1);
	}

	@Test
	void aFileChangedAfterTheCheckEndsShortOfItsLengthAndIsAuditedAsFailure() throws Exception {
		SonrisaUserDetails actor = admin();
		StoredFile stored = files.store(actor, "x.pdf", FileCategory.GENERAL, stream(pdf()));
		java.io.ByteArrayOutputStream sink = new java.io.ByteArrayOutputStream();

		try (VerifiedDownload opened = files.open(actor, stored.id())) {
			// First pass done; alter a byte in place before the second pass.
			byte[] tampered = Files.readAllBytes(pathOf(stored));
			tampered[tampered.length - 1] ^= 0x01;
			Files.write(pathOf(stored), tampered, StandardOpenOption.TRUNCATE_EXISTING);

			assertThatThrownBy(() -> opened.writeTo(sink)).isInstanceOf(IOException.class);
		}

		assertThat(sink.size()).isLessThan((int) stored.sizeBytes());
		assertThat(audit("FILE_DOWNLOADED", "FAILURE", actor)).isEqualTo(1);
		assertThat(audit("FILE_DOWNLOADED", "SUCCESS", actor)).isZero();
	}

	@Test
	void requiresReadPermissionAndDoesNotServeDeletedOrUnknownFiles() {
		SonrisaUserDetails actor = admin();
		StoredFile stored = files.store(actor, "x.pdf", FileCategory.GENERAL, stream(pdf()));
		SonrisaUserDetails writeOnly = actorWith("file:write");

		assertThatThrownBy(() -> files.open(writeOnly, stored.id())).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> files.metadata(writeOnly, stored.id())).isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> files.open(actor, UUID.randomUUID())).isInstanceOf(ApiException.class);

		jdbc.sql("UPDATE stored_file SET deleted_at = now() WHERE id = :id").param("id", stored.id()).update();
		assertThatThrownBy(() -> files.open(actor, stored.id())).isInstanceOf(ApiException.class);
		assertThatThrownBy(() -> files.metadata(actor, stored.id())).isInstanceOf(ApiException.class);
	}

	@Test
	void databaseRejectsInvalidMetadata() {
		SonrisaUserDetails actor = admin();
		StoredFile stored = files.store(actor, "x.pdf", FileCategory.GENERAL, stream(pdf()));

		assertThatThrownBy(() -> jdbc.sql("UPDATE stored_file SET sha256 = 'not-a-hash' WHERE id = :id")
				.param("id", stored.id()).update()).isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> jdbc.sql("UPDATE stored_file SET category = 'PATIENT_RECORD' WHERE id = :id")
				.param("id", stored.id()).update()).isInstanceOf(DataAccessException.class);
	}

	// ---- HTTP --------------------------------------------------------------------------------------------------

	/** Performs the download (a streamed body, so the async dispatch is needed) and checks the hardened headers. */
	private byte[] streamed(ApiClient client, UUID id) throws Exception {
		MvcResult started = client.get("/api/files/" + id + "/content")
				.andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted())
				.andReturn();
		return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch(started))
				.andExpect(status().isOk())
				.andExpect(header().string("Content-Type", "application/pdf"))
				.andExpect(header().string("Content-Disposition", containsString("attachment")))
				.andExpect(header().string("X-Content-Type-Options", "nosniff"))
				.andExpect(header().string("Cache-Control", containsString("no-store")))
				.andExpect(header().exists("Content-Length"))
				.andExpect(header().doesNotExist("Location"))
				.andReturn().getResponse().getContentAsByteArray();
	}

	@Test
	void adminDownloadsWithHardenedHeadersAndTheDownloadIsAudited() throws Exception {
		SonrisaUserDetails owner = admin();
		byte[] data = pdf();
		StoredFile stored = files.store(owner, "Informe final.pdf", FileCategory.GENERAL, stream(data));
		String email = createUser("ADMIN");
		ApiClient client = loggedIn(email);

		client.get("/api/files/" + stored.id()).andExpect(status().isOk())
				.andExpect(jsonPath("$.id").value(stored.id().toString()))
				.andExpect(jsonPath("$.contentType").value("application/pdf"))
				.andExpect(jsonPath("$.sha256").value(sha256(data)))
				.andExpect(jsonPath("$.storageKey").doesNotExist());

		byte[] body = streamed(client, stored.id());
		assertThat(body).isEqualTo(data);
		assertThat(auditCount("FILE_DOWNLOADED", email)).isEqualTo(1);
	}

	@Test
	void adminCannotReadAClinicalDocumentByItsFileId() throws Exception {
		StoredFile stored = files.store(admin(), "x.pdf", FileCategory.DOCUMENT, stream(pdf()));
		String email = createUser("ADMIN");
		ApiClient client = loggedIn(email);

		client.get("/api/files/" + stored.id()).andExpect(status().isNotFound());
		client.get("/api/files/" + stored.id() + "/content").andExpect(status().isNotFound())
				.andExpect(content -> assertThat(content.getResponse().getContentAsString()).doesNotContain("%PDF"));
		assertThat(auditCount("FILE_DOWNLOADED", email)).isEqualTo(2);
	}

	@Test
	void dentistAndAssistantAreForbiddenAndAnonymousIsUnauthorized() throws Exception {
		StoredFile stored = files.store(admin(), "x.pdf", FileCategory.GENERAL, stream(pdf()));
		String url = "/api/files/" + stored.id();

		for (String role : new String[] { "DENTIST", "ASSISTANT" }) {
			ApiClient client = loggedIn(createUser(role));
			client.get(url).andExpect(status().isForbidden());
			client.get(url + "/content").andExpect(status().isForbidden())
					.andExpect(content -> assertThat(content.getResponse().getContentAsString()).doesNotContain("%PDF"));
		}
		client().get(url).andExpect(status().isUnauthorized());
		client().get(url + "/content").andExpect(status().isUnauthorized());
	}

	@Test
	void unknownDeletedAndMalformedIdsAreNotServed() throws Exception {
		SonrisaUserDetails owner = admin();
		StoredFile stored = files.store(owner, "x.pdf", FileCategory.GENERAL, stream(pdf()));
		jdbc.sql("UPDATE stored_file SET deleted_at = now() WHERE id = :id").param("id", stored.id()).update();
		ApiClient client = loggedIn(createUser("ADMIN"));

		client.get("/api/files/" + stored.id() + "/content").andExpect(status().isNotFound());
		client.get("/api/files/" + stored.id()).andExpect(status().isNotFound());
		client.get("/api/files/" + UUID.randomUUID()).andExpect(status().isNotFound());
		client.get("/api/files/not-a-uuid/content").andExpect(status().isBadRequest());
	}

	@Test
	void corruptedFilesAreNotServedOverHttp() throws Exception {
		SonrisaUserDetails owner = admin();
		StoredFile stored = files.store(owner, "x.pdf", FileCategory.GENERAL, stream(pdf()));
		byte[] tampered = Files.readAllBytes(pathOf(stored));
		tampered[10] ^= 0x01;
		Files.write(pathOf(stored), tampered, StandardOpenOption.TRUNCATE_EXISTING);

		loggedIn(createUser("ADMIN")).get("/api/files/" + stored.id() + "/content")
				.andExpect(status().isInternalServerError())
				.andExpect(header().doesNotExist("Content-Disposition"))
				.andExpect(content -> assertThat(content.getResponse().getContentAsByteArray()).isNotEqualTo(tampered));
	}

	@Test
	void storedBytesAreNotReachableThroughAnyStaticOrUploadUrl() throws Exception {
		StoredFile stored = files.store(admin(), "x.pdf", FileCategory.GENERAL, stream(pdf()));
		String key = stored.storageKey().toString();
		ApiClient client = loggedIn(createUser("ADMIN"));

		for (String url : List.of("/" + key, "/files/" + key, "/static/" + key, "/uploads/" + key, "/var/storage/" + key,
				"/api/files/" + key + "/content", "/api/files/" + key)) {
			client.get(url).andExpect(status().is4xxClientError())
					.andExpect(content -> assertThat(content.getResponse().getContentAsString()).doesNotContain("%PDF"));
			client().get(url).andExpect(status().isUnauthorized());
		}
		// The storage key is not a file id, and there is no upload endpoint yet.
		client.post("/api/files", "{}").andExpect(status().isForbidden());
		client.get("/api/files").andExpect(status().is4xxClientError());
	}

	@Test
	void theRootIsNotInsideTheRepositoryOrResources() {
		String normalized = root().toAbsolutePath().normalize().toString().replace('\\', '/');

		assertThat(normalized).doesNotContain("/src/main/resources").doesNotContain("/target/classes")
				.doesNotContain("/static/");
		assertThat(Path.of("").toAbsolutePath().normalize()).isNotEqualTo(root().toAbsolutePath().normalize());
		assertThat(root().toAbsolutePath().normalize().startsWith(Path.of("").toAbsolutePath().normalize())).isFalse();
	}
}
