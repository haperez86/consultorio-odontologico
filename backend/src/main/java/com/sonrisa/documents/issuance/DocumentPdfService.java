package com.sonrisa.documents.issuance;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.sonrisa.documents.core.DocumentContent;
import com.sonrisa.documents.core.DocumentContent.SignerRole;
import com.sonrisa.documents.issuance.DocumentRepository.DocRow;
import com.sonrisa.documents.issuance.DocumentRepository.EvidenceRow;
import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;
import com.sonrisa.documents.issuance.DocumentRepository.SessionRowData;
import com.sonrisa.documents.issuance.DocumentRepository.VersionInfo;
import com.sonrisa.documents.render.PdfDocumentRenderer;
import com.sonrisa.documents.render.PdfDocumentRenderer.RenderContext;
import com.sonrisa.documents.render.PdfDocumentRenderer.SessionRow;
import com.sonrisa.documents.render.PdfDocumentRenderer.SignatureView;
import com.sonrisa.documents.templates.StoredTemplateContent;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.application.VerifiedDownload;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Renders the issued PDF and the final signed PDF from the frozen snapshot of a document. */
@Component
class DocumentPdfService {

	/** Internal permission carried by {@link #internalActor}: file access done on behalf of an already authorized operation. */
	static final String INTERNAL = "document:internal";

	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'");

	private final PdfDocumentRenderer renderer = new PdfDocumentRenderer();
	private final FileService files;
	private final JsonMapper json;
	private final FidelityPdfService fidelity;

	DocumentPdfService(FileService files, JsonMapper json, FidelityPdfService fidelity) {
		this.files = files;
		this.json = json;
		this.fidelity = fidelity;
	}

	/** An actor for stored-file operations: the caller already checked the real permission of the operation. */
	static SonrisaUserDetails internalActor(UUID userId, String email) {
		return new SonrisaUserDetails(userId, email == null ? "system@local" : email, "system", "", true, false, Set.of(),
				Set.of(INTERNAL));
	}

	/** Called before a signature is recorded: a fidelity document must still be signable with the map it was issued with. */
	void assertSignable(DocRow doc, VersionInfo version, SonrisaUserDetails actor) {
		if (version.originalFileId() == null || doc.unsignedFileId() == null) {
			return;
		}
		fidelity.mapOf(version.templateCode()).ifPresent(config -> fidelity.assertSameMap(config, read(doc.unsignedFileId(), actor)));
	}

	StoredTemplateContent parse(VersionInfo version) {
		try {
			return json.readValue(version.contentJson(), StoredTemplateContent.class);
		}
		catch (JacksonException ex) {
			throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "El contenido de la plantilla no se pudo leer.");
		}
	}

	byte[] read(UUID fileId, SonrisaUserDetails actor) {
		try (VerifiedDownload download = files.open(actor, fileId, INTERNAL)) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			download.writeTo(out);
			return out.toByteArray();
		}
		catch (IOException ex) {
			throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "No fue posible leer un archivo del documento.");
		}
	}

	/** Field values as the text the PDF prints; lists are joined. */
	Map<String, String> printable(String fieldValuesJson) {
		Map<String, String> out = new LinkedHashMap<>();
		JsonNode node = json.readTree(fieldValuesJson);
		node.properties().forEach(e -> {
			JsonNode v = e.getValue();
			if (v.isArray()) {
				List<String> parts = new java.util.ArrayList<>();
				v.forEach(x -> parts.add(x.asString()));
				out.put(e.getKey(), String.join(", ", parts));
			}
			else if (!v.isNull()) {
				out.put(e.getKey(), v.asString());
			}
		});
		return out;
	}

	/**
	 * @param doc the document as stored (its snapshot is what is printed)
	 * @param signed evidence and participants to show in the signature blocks; empty for the issued or preview PDF
	 */
	byte[] render(DocRow doc, VersionInfo version, String traceability, List<ParticipantRow> participants,
			List<EvidenceRow> evidence, List<SessionRowData> sessions, SonrisaUserDetails actor) {
		return render(doc, version, traceability, participants, evidence, sessions, actor, false);
	}

	/** Preview of a draft: same path as the issued document, with a notice in the margin and tolerant of missing data. */
	byte[] renderPreview(DocRow doc, VersionInfo version, List<ParticipantRow> participants, SonrisaUserDetails actor) {
		return render(doc, version, "VISTA PREVIA - no es el documento emitido", participants, List.of(), List.of(), actor, true);
	}

	private byte[] render(DocRow doc, VersionInfo version, String traceability, List<ParticipantRow> participants,
			List<EvidenceRow> evidence, List<SessionRowData> sessions, SonrisaUserDetails actor, boolean preview) {
		var fidelityMap = version.originalFileId() == null ? java.util.Optional.<com.sonrisa.documents.overlay.FieldMapConfig>empty()
				: fidelity.mapOf(version.templateCode());
		if (fidelityMap.isPresent()) {
			if (!evidence.isEmpty() && doc.unsignedFileId() != null) {
				byte[] issued = read(doc.unsignedFileId(), actor);
				if (FidelityPdfService.isFidelityPdf(issued)) {
					return fidelity.signed(fidelityMap.get(), issued, participants, evidence, fileId -> read(fileId, actor));
				}
			}
			else if (evidence.isEmpty()) {
				return fidelity.issued(fidelityMap.get(), read(version.originalFileId(), actor), printable(doc.fieldValuesJson()),
						participants, preview ? DocumentService.trace(doc, version) : traceability, preview);
			}
		}
		StoredTemplateContent stored = parse(version);
		Map<String, byte[]> images = new HashMap<>();
		stored.images().forEach((ref, image) -> images.put(ref, read(image.fileId(), actor)));
		Map<UUID, ParticipantRow> byId = new HashMap<>();
		participants.forEach(p -> byId.put(p.id(), p));
		Map<SignerRole, SignatureView> signatures = new EnumMap<>(SignerRole.class);
		for (EvidenceRow e : evidence) {
			ParticipantRow p = byId.get(e.participantId());
			if (p == null) {
				continue;
			}
			SignerRole role = SignerRole.valueOf(p.role());
			String documentText = p.documentNumber() == null ? null
					: (p.documentType() == null ? "" : p.documentType() + " ") + p.documentNumber();
			byte[] stroke = e.strokeFileId() == null ? null : read(e.strokeFileId(), actor);
			signatures.putIfAbsent(role, new SignatureView(p.fullName(), documentText, stamp(e.signedAt()), stroke));
		}
		List<SessionRow> rows = sessions.stream().map(s -> new SessionRow(s.sessionDate().toString(), s.procedure(),
				s.toothCode() != null ? String.valueOf(s.toothCode()) : s.wireText(), null)).toList();
		RenderContext ctx = new RenderContext(printable(doc.fieldValuesJson()), signatures, rows, images, traceability);
		DocumentContent content = stored.content();
		return renderer.render(content, ctx);
	}

	static String stamp(OffsetDateTime at) {
		return STAMP.format(at.withOffsetSameInstant(ZoneOffset.UTC));
	}
}
