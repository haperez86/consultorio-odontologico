package com.sonrisa.storage.web;

import static com.sonrisa.support.RoleSessions.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.StoragePort;
import com.sonrisa.storage.domain.StoredFile;
import com.sonrisa.storage.persistence.StoredFileRepository;
import com.sonrisa.support.NoOpTransactionManager;
import com.sonrisa.support.WebSecurityImports;

/** Who can read what through {@code /api/files}, with the real security rules and file service and no database. */
@WebMvcTest(controllers = FileController.class)
@Import({ WebSecurityImports.class, FileService.class, NoOpTransactionManager.class })
@EnableConfigurationProperties(SonrisaProperties.class)
class FileAccessWebTest {

	private static final byte[] PDF = "%PDF-1.7 synthetic content".getBytes(StandardCharsets.US_ASCII);

	@TempDir
	Path dir;

	@Autowired
	private MockMvc mvc;
	@MockitoBean
	private StoredFileRepository repository;
	@MockitoBean
	private StoragePort storage;
	@MockitoBean
	private AuditService audit;

	private StoredFile stored(FileCategory category) throws Exception {
		UUID key = UUID.randomUUID();
		Path bytes = Files.write(dir.resolve(key.toString()), PDF);
		String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(PDF));
		StoredFile file = new StoredFile(UUID.randomUUID(), key, "documento-firmado-sintetico.pdf", "application/pdf", PDF.length, sha,
				category, UUID.randomUUID(), Instant.now(), null);
		when(repository.findById(file.id())).thenReturn(Optional.of(file));
		when(storage.openChannel(key)).thenAnswer(call -> Files.newByteChannel(bytes));
		return file;
	}

	private String notFoundBody(String url) throws Exception {
		return mvc.perform(get(url).with(as("ADMIN"))).andExpect(status().isNotFound()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
	}

	@Test
	void adminCannotReadAClinicalDocumentAndTheAttemptIsAudited() throws Exception {
		StoredFile document = stored(FileCategory.DOCUMENT);

		for (String suffix : new String[] { "", "/content" }) {
			assertThat(notFoundBody("/api/files/" + document.id() + suffix)).doesNotContain("%PDF").doesNotContain("documento-firmado")
					.doesNotContain(document.sha256()).doesNotContain("DOCUMENT");
		}

		verify(storage, never()).openChannel(any());
		verify(audit, org.mockito.Mockito.times(2)).record(eq(AuditEventType.FILE_DOWNLOADED), eq(AuditOutcome.FAILURE), any(),
				eq("admin@example.test"), any(), org.mockito.ArgumentMatchers.argThat(d -> "CATEGORY_NOT_ALLOWED".equals(d.get("problem"))));
	}

	@Test
	void aClinicalDocumentIsIndistinguishableFromAnUnknownId() throws Exception {
		StoredFile document = stored(FileCategory.DOCUMENT);
		UUID unknown = UUID.randomUUID();

		assertThat(notFoundBody("/api/files/" + document.id()).replace(document.id().toString(), "ID"))
				.isEqualTo(notFoundBody("/api/files/" + unknown).replace(unknown.toString(), "ID"));
	}

	@ParameterizedTest
	@EnumSource(FileCategory.class)
	void assistantDentistAndAnonymousNeverUseTheGenericEndpoint(FileCategory category) throws Exception {
		StoredFile file = stored(category);

		for (String suffix : new String[] { "", "/content" }) {
			mvc.perform(get("/api/files/" + file.id() + suffix).with(as("ASSISTANT"))).andExpect(status().isForbidden());
			// The dentist reads clinical documents through /api/patient-documents, never by file id.
			mvc.perform(get("/api/files/" + file.id() + suffix).with(as("DENTIST"))).andExpect(status().isForbidden());
			mvc.perform(get("/api/files/" + file.id() + suffix)).andExpect(status().isUnauthorized());
		}
		verify(storage, never()).openChannel(any());
	}

	@Test
	void manipulatedIdentifiersAreNotServed() throws Exception {
		StoredFile file = stored(FileCategory.GENERAL);

		notFoundBody("/api/files/" + file.storageKey() + "/content"); // the storage key is not an id
		notFoundBody("/api/files/" + UUID.randomUUID() + "/content");
		mvc.perform(get("/api/files/not-a-uuid/content").with(as("ADMIN"))).andExpect(status().isBadRequest());
		verify(storage, never()).openChannel(any());
	}

	@ParameterizedTest
	@EnumSource(value = FileCategory.class, names = "DOCUMENT", mode = EnumSource.Mode.EXCLUDE)
	void adminStillReadsNonClinicalCategories(FileCategory category) throws Exception {
		StoredFile file = stored(category);

		mvc.perform(get("/api/files/" + file.id()).with(as("ADMIN"))).andExpect(status().isOk());
		var started = mvc.perform(get("/api/files/" + file.id() + "/content").with(as("ADMIN"))).andExpect(request().asyncStarted())
				.andReturn();
		assertThat(mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray())
				.isEqualTo(PDF);
	}
}
