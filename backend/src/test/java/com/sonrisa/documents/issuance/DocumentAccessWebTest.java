package com.sonrisa.documents.issuance;

import static com.sonrisa.support.RoleSessions.as;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.documents.issuance.DocumentRepository.DocRow;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.StoragePort;
import com.sonrisa.storage.domain.StoredFile;
import com.sonrisa.storage.persistence.StoredFileRepository;
import com.sonrisa.support.NoOpTransactionManager;
import com.sonrisa.support.WebSecurityImports;

/** Clinical documents are downloaded through their own endpoint, which resolves the file from the document row. No database. */
@WebMvcTest(controllers = PatientDocumentController.class)
@Import({ WebSecurityImports.class, FileService.class, DocumentDeliveryService.class, NoOpTransactionManager.class })
@EnableConfigurationProperties(SonrisaProperties.class)
class DocumentAccessWebTest {

	@TempDir
	Path dir;

	@Autowired
	private MockMvc mvc;
	@MockitoBean
	private DocumentRepository repository;
	@MockitoBean
	private StoredFileRepository storedFiles;
	@MockitoBean
	private StoragePort storage;
	@MockitoBean
	private AuditService audit;
	@MockitoBean
	private DocumentService documents;
	@MockitoBean
	private SigningService signing;
	@MockitoBean
	private DocumentApprovalService approvals;
	@MockitoBean
	private DocumentPdfService pdfs;

	private DocRow first;
	private DocRow second;

	@BeforeEach
	void twoPatientsWithOneSignedDocumentEach() throws Exception {
		first = signedDocument("%PDF-1.7 first synthetic patient");
		second = signedDocument("%PDF-1.7 second synthetic patient");
	}

	private DocRow signedDocument(String content) throws Exception {
		byte[] bytes = content.getBytes(StandardCharsets.US_ASCII);
		String sha = SigningService.sha256(content);
		UUID key = UUID.randomUUID();
		Path path = Files.write(dir.resolve(key.toString()), bytes);
		StoredFile file = new StoredFile(UUID.randomUUID(), key, "x.pdf", "application/pdf", bytes.length, sha, FileCategory.DOCUMENT,
				UUID.randomUUID(), Instant.now(), null);
		when(storedFiles.findById(file.id())).thenReturn(Optional.of(file));
		when(storage.openChannel(key)).thenAnswer(call -> Files.newByteChannel(path));
		DocRow doc = SigningFixtures.document(UUID.randomUUID(), UUID.randomUUID(), "FIRMADO", file.id(), sha, file.id(), sha);
		when(repository.find(doc.id())).thenReturn(Optional.of(doc));
		return doc;
	}

	private static String url(UUID id, String file) {
		return "/api/patient-documents/" + id + "/pdf?file=" + file;
	}

	@Test
	void anAuthorizedDentistDownloadsExactlyTheRequestedDocument() throws Exception {
		for (String file : new String[] { "final", "issued" }) {
			var started = mvc.perform(get(url(first.id(), file)).with(as("DENTIST"))).andExpect(request().asyncStarted()).andReturn();
			String body = mvc.perform(asyncDispatch(started)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
			assertThat(body).isEqualTo("%PDF-1.7 first synthetic patient");
		}
	}

	@Test
	void adminAssistantAndAnonymousAreDenied() throws Exception {
		for (String file : new String[] { "final", "issued", "filled", "original" }) {
			mvc.perform(get(url(first.id(), file)).with(as("ADMIN"))).andExpect(status().isForbidden());
			mvc.perform(get(url(first.id(), file)).with(as("ASSISTANT"))).andExpect(status().isForbidden());
			mvc.perform(get(url(first.id(), file))).andExpect(status().isUnauthorized());
		}
		verify(storage, never()).openChannel(any());
	}

	@Test
	void fileIdsPatientIdsAndUnknownIdsAreNotDocumentIds() throws Exception {
		for (UUID id : new UUID[] { first.finalFileId(), first.patientId(), UUID.randomUUID() }) {
			mvc.perform(get(url(id, "final")).with(as("DENTIST"))).andExpect(status().isNotFound());
		}
		verify(storage, never()).openChannel(any());
	}

	@Test
	void aFilledCopyRegisteredWithAnotherPatientsFileIsNotDelivered() throws Exception {
		var copy = new DocumentRepository.FilledCopy(first.id(), first.templateVersionId(), second.unsignedFileId(), second.unsignedSha(),
				null, null);
		when(repository.filledCopy(first.id())).thenReturn(Optional.of(copy));

		mvc.perform(get(url(first.id(), "filled")).with(as("DENTIST"))).andExpect(status().isConflict());
		verify(storage, never()).openChannel(any());
	}
}
