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
import com.sonrisa.documents.fidelity.TemplateFidelityService;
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
import com.sonrisa.documents.professional.VerifiedProfessional;
import com.sonrisa.documents.templates.SignatureAreaPolicy;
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
	private final TemplateFidelityService assets;

	DocumentPdfService(FileService files, JsonMapper json, FidelityPdfService fidelity, TemplateFidelityService assets) {
		this.assets = assets;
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
		mapOf(version).ifPresent(config -> {
			byte[] issued = read(doc.unsignedFileId(), actor);
			fidelity.assertSameMap(config, issued);
			// the base PDF the document was issued on must still be the one persisted with this version
			assets.persistedBaseSha(version.id()).ifPresent(sha -> {
				String issuedOn = FidelityPdfService.provenance(issued).get(FidelityPdfService.BASE_KEY);
				if (issuedOn != null && !issuedOn.equals(sha)) {
					throw new ApiException(HttpStatus.CONFLICT,
							"El PDF base del formato no es el usado al emitir este documento. Anule el borrador y emita uno nuevo.");
				}
			});
		});
	}

	/** Roles that have a signature area in this version: from its field map when it is a clinic format, else from its printed places. */
	Set<String> rolesWithArea(VersionInfo version) {
		var map = mapOf(version);
		return SignatureAreaPolicy.rolesWithArea(parse(version).content(), map);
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

	/** The reviewed map of this very version (persisted, hash-checked), else the transitional one; empty for structured formats. */
	java.util.Optional<com.sonrisa.documents.overlay.FieldMapConfig> mapOf(VersionInfo version) {
		return version.originalFileId() == null ? java.util.Optional.empty()
				: assets.mapOf(version.id(), version.templateCode(), true);
	}

	/** Whether the format prints the clinical record number ({@code record.number} in its map) and whether it is mandatory. */
	enum RecordNumberUse { NONE, OPTIONAL, REQUIRED }

	RecordNumberUse recordNumberUse(VersionInfo version, List<DocumentRepository.FieldDef> fields) {
		RecordNumberUse use = RecordNumberUse.NONE;
		if (version.originalFileId() != null) {
			var spec = mapOf(version).flatMap(c -> c.fields().stream()
					.filter(f -> "record.number".equals(f.key())).findFirst());
			if (spec.isPresent()) {
				use = spec.get().required() ? RecordNumberUse.REQUIRED : RecordNumberUse.OPTIONAL;
			}
		}
		for (var f : fields) {
			if ("record_number".equals(f.key())) {
				use = f.required() ? RecordNumberUse.REQUIRED : (use == RecordNumberUse.NONE ? RecordNumberUse.OPTIONAL : use);
			}
		}
		return use;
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
		return render(doc, version, traceability, participants, evidence, sessions, actor, false, null);
	}

	/** Issuing: {@code professional} is the verified identity that the same transaction freezes in the document's snapshot. */
	byte[] renderIssued(DocRow doc, VersionInfo version, String traceability, List<ParticipantRow> participants,
			VerifiedProfessional professional, SonrisaUserDetails actor) {
		return render(doc, version, traceability, participants, List.of(), List.of(), actor, false, professional);
	}

	/** Preview of a draft: same path as the issued document, with a notice in the margin and tolerant of missing data. */
	byte[] renderPreview(DocRow doc, VersionInfo version, List<ParticipantRow> participants, VerifiedProfessional professional,
			SonrisaUserDetails actor) {
		return render(doc, version, "VISTA PREVIA - no es el documento emitido", participants, List.of(), List.of(), actor, true, professional);
	}

	private byte[] render(DocRow doc, VersionInfo version, String traceability, List<ParticipantRow> participants,
			List<EvidenceRow> evidence, List<SessionRowData> sessions, SonrisaUserDetails actor, boolean preview,
			VerifiedProfessional professional) {
		var fidelityMap = mapOf(version);
		if (fidelityMap.isPresent()) {
			if (!evidence.isEmpty() && doc.unsignedFileId() != null) {
				byte[] issued = read(doc.unsignedFileId(), actor);
				if (FidelityPdfService.isFidelityPdf(issued)) {
					return fidelity.signed(fidelityMap.get(), issued, participants, evidence, fileId -> read(fileId, actor));
				}
			}
			else if (evidence.isEmpty()) {
				var base = assets.assetsOf(version.id(), version.templateCode(), version.originalFileId(), fileId -> read(fileId, actor))
						.orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "El formato no tiene mapa ni PDF base."));
				return fidelity.issued(base.config(), base.originalSha256(), base.basePdf(), printable(doc.fieldValuesJson()), professional,
						participants, preview ? DocumentService.trace(doc, version) : traceability, preview);
			}
		}
		StoredTemplateContent stored = parse(version);
		Map<String, byte[]> images = new HashMap<>();
		stored.images().forEach((ref, image) -> images.put(ref, read(image.fileId(), actor)));
		Map<UUID, ParticipantRow> byId = new HashMap<>();
		participants.forEach(p -> byId.put(p.id(), p));
		Map<SignerRole, SignatureView> signatures = new EnumMap<>(SignerRole.class);
		Set<SignerRole> places = SignatureAreaPolicy.printedPlaces(stored.content());
		List<EvidenceRow> ordered = new java.util.ArrayList<>(evidence);
		// a minor's area is signed by the legal representative, never by the child: the representative is placed first
		ordered.sort(java.util.Comparator.comparingInt(e -> byId.get(e.participantId()) != null
				&& "LEGAL_REPRESENTATIVE".equals(byId.get(e.participantId()).role()) ? 0 : 1));
		for (EvidenceRow e : ordered) {
			ParticipantRow p = byId.get(e.participantId());
			if (p == null) {
				continue;
			}
			// the signature goes to the area of its own participant (the representative uses the patient's area when the
			// format prints none for them); with no area at all it is not drawn in another participant's space
			SignerRole role = SignatureAreaPolicy.placeFor(SignerRole.valueOf(p.role()), places).orElse(null);
			if (role == null) {
				continue;
			}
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
