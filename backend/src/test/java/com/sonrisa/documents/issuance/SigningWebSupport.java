package com.sonrisa.documents.issuance;

import static com.sonrisa.support.RoleSessions.as;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;
import com.sonrisa.documents.professional.ProfessionalSnapshots;
import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.StoredFile;
import com.sonrisa.support.NoOpTransactionManager;
import com.sonrisa.support.WebSecurityImports;

/** The real controllers, security rules and {@link SigningService} over in-memory state: no database, no real data. */
@WebMvcTest(controllers = { PatientDocumentController.class, PublicSigningController.class })
@Import({ WebSecurityImports.class, SigningService.class, SimulatedDelivery.class, NoOpTransactionManager.class })
@EnableConfigurationProperties(SonrisaProperties.class)
abstract class SigningWebSupport {

	static final String SIGNATURE = "{\"readComplete\":true,\"acceptedStatements\":[\"READ_COMPLETE\",\"EXPRESS_ACCEPTANCE\"],\"strokePng\":\""
			+ drawnStroke() + "\"}";

	private static String drawnStroke() {
		try {
			return DocumentTestSupport.stroke();
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@Autowired
	MockMvc mvc;
	@MockitoBean
	DocumentRepository repository;
	@MockitoBean
	DocumentService documents;
	@MockitoBean
	DocumentPdfService pdf;
	@MockitoBean
	DocumentDeliveryService delivery;
	@MockitoBean
	DocumentApprovalService approvals;
	@MockitoBean
	ProfessionalSnapshots snapshots;
	@MockitoBean
	RepresentationGuard representation;
	@MockitoBean
	FileService files;
	@MockitoBean
	AuditService audit;

	SigningFixtures state;
	ParticipantRow patient;

	@BeforeEach
	void issuedDocument() {
		state = new SigningFixtures();
		state.wire(repository, documents);
		patient = state.pendingDocument("Paciente Sintético Uno");
		when(pdf.read(any(), any())).thenAnswer(c -> ("%PDF " + c.getArgument(0)).getBytes(StandardCharsets.US_ASCII));
		when(pdf.render(any(), any(), anyString(), any(), any(), any(), any())).thenReturn("%PDF signed".getBytes(StandardCharsets.US_ASCII));
		when(files.store(any(), anyString(), anyString(), any(), any(), anyString())).thenReturn(new StoredFile(UUID.randomUUID(),
				UUID.randomUUID(), "x.pdf", "application/pdf", 1, "b".repeat(64), FileCategory.DOCUMENT, UUID.randomUUID(), Instant.now(), null));
	}

	ResultActions requestLink(String role, UUID documentId, UUID participantId) throws Exception {
		return mvc.perform(post("/api/patient-documents/" + documentId + "/participants/" + participantId + "/signing-link").with(as(role))
				.cookie(new jakarta.servlet.http.Cookie("XSRF-TOKEN", "t")).header("X-XSRF-TOKEN", "t"));
	}

	ResultActions pub(String step, String token, String otp) throws Exception {
		return mvc.perform(post("/api/public/signing/" + step).contentType(MediaType.APPLICATION_JSON)
				.content("{\"token\":\"" + token + "\",\"otp\":\"" + otp + "\",\"signature\":" + SIGNATURE + "}"));
	}
}
