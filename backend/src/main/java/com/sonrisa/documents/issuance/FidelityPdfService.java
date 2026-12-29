package com.sonrisa.documents.issuance;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.sonrisa.clinic.application.ClinicService;
import com.sonrisa.documents.fidelity.BasePdfProvider;
import com.sonrisa.documents.fidelity.FieldMapProvider;
import com.sonrisa.documents.issuance.DocumentRepository.EvidenceRow;
import com.sonrisa.documents.issuance.DocumentRepository.ParticipantRow;
import com.sonrisa.documents.overlay.FieldFiller;
import com.sonrisa.documents.overlay.FieldLocationException;
import com.sonrisa.documents.overlay.FieldMapConfig;
import com.sonrisa.documents.professional.VerifiedProfessional;
import com.sonrisa.documents.overlay.FieldMapConfig.FieldSpec;
import com.sonrisa.documents.overlay.FieldValueException;
import com.sonrisa.shared.web.ApiException;

/**
 * The fidelity path: DOCX original → base PDF → fields filled where the format has its blanks → signatures inside their own
 * areas. The page is never rebuilt, so what the clinic loaded is what the patient reads and signs.
 *
 * <p>Participant slots: {@code patient} is the patient or, for a minor, the legal representative (the same column of the
 * format); {@code professional} is the treating dentist; {@code witness} is optional.
 */
@Component
class FidelityPdfService {

	static final String MARKER_KEY = "SonrisaRender";
	static final String MARKER = "fidelity-1";
	static final String ORIGINAL_KEY = "SonrisaOriginalSha256";
	static final String BASE_KEY = "SonrisaBaseSha256";
	static final String MAP_KEY = "SonrisaFieldMapSha256";
	/** Keys of the orthodontic clinical data (V20); the same in the database, the API, the V18 map and the document snapshot. */
	static final List<String> CLINICAL_KEYS = com.sonrisa.clinical.orthodontics.domain.OrthodonticField.keys();
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
	private static final DateTimeFormatter MARK_STAMP = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

	private final FieldMapProvider maps;
	private final BasePdfProvider basePdfs;
	private final FieldFiller filler;
	private final java.util.function.Supplier<ZoneId> zone;
	private final tools.jackson.databind.json.JsonMapper json;

	@org.springframework.beans.factory.annotation.Autowired
	FidelityPdfService(FieldMapProvider maps, BasePdfProvider basePdfs, FieldFiller filler, ClinicService clinic,
			tools.jackson.databind.json.JsonMapper json) {
		this(maps, basePdfs, filler, clinic::zone, json);
	}

	FidelityPdfService(FieldMapProvider maps, BasePdfProvider basePdfs, FieldFiller filler, java.util.function.Supplier<ZoneId> zone,
			tools.jackson.databind.json.JsonMapper json) {
		this.maps = maps;
		this.basePdfs = basePdfs;
		this.filler = filler;
		this.zone = zone;
		this.json = json;
	}

	/** Hash of the reviewed map: the issued PDF records it so signatures are placed with the same map it was issued with. */
	String mapHash(FieldMapConfig config) {
		return com.sonrisa.documents.importer.DocxPackageValidator.sha256(json.writeValueAsString(config).getBytes(java.nio.charset.StandardCharsets.UTF_8));
	}

	/** Refuses early (before any signature is recorded) when the reviewed map is no longer the one the document was issued with. */
	void assertSameMap(FieldMapConfig config, byte[] issuedPdf) {
		String issuedWith = provenance(issuedPdf).get(MAP_KEY);
		if (issuedWith != null && !issuedWith.equals(mapHash(config))) {
			throw new ApiException(HttpStatus.CONFLICT,
					"El mapa del formato cambió desde que se emitió este documento. Anule el borrador y emita uno nuevo.");
		}
	}

	/** Provenance recorded inside every PDF of this path (empty for PDFs of the structured renderer). */
	static Map<String, String> provenance(byte[] pdf) {
		Map<String, String> out = new LinkedHashMap<>();
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			var info = doc.getDocumentInformation();
			for (String key : List.of(MARKER_KEY, ORIGINAL_KEY, BASE_KEY, MAP_KEY)) {
				String v = info.getCustomMetadataValue(key);
				if (v != null) {
					out.put(key, v);
				}
			}
		}
		catch (IOException ex) {
			return Map.of();
		}
		return out;
	}

	Optional<FieldMapConfig> mapOf(String templateCode) {
		return maps.forTemplate(templateCode);
	}

	static boolean isFidelityPdf(byte[] pdf) {
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			return MARKER.equals(doc.getDocumentInformation().getCustomMetadataValue(MARKER_KEY));
		}
		catch (IOException ex) {
			return false;
		}
	}

	// ---- issued / preview ------------------------------------------------------------------------------------------

	/**
	 * The document ready to be read and signed: every automatic and professional-confirmed blank filled, signature areas
	 * still empty. A preview tolerates missing values; issuing does not.
	 */
	byte[] issued(FieldMapConfig config, byte[] originalDocx, Map<String, String> snapshot, VerifiedProfessional professional,
			List<ParticipantRow> participants,
			String traceability, boolean preview) {
		return issued(config, com.sonrisa.documents.importer.DocxPackageValidator.sha256(originalDocx), basePdfs.basePdf(originalDocx),
				snapshot, professional, participants, traceability, preview);
	}

	/** V18: draws on a base PDF that already exists (the one persisted with the template version); nothing is converted here. */
	byte[] issued(FieldMapConfig config, String originalSha256, byte[] base, Map<String, String> snapshot,
			VerifiedProfessional professional, List<ParticipantRow> participants, String traceability, boolean preview) {
		Map<String, String> values = new LinkedHashMap<>(automaticValues(config, snapshot, professional, participants));
		FieldMapConfig effective = preview ? relaxed(config) : config;
		try {
			filler.locateSignatures(base, config); // refuse early when a signature area cannot hold a signature
			byte[] filled = filler.fill(base, effective, values, SelectionRules.confirmed(config, snapshot)).pdf();
			return mark(filled, traceability, preview, Map.of(ORIGINAL_KEY, originalSha256,
					BASE_KEY, com.sonrisa.documents.importer.DocxPackageValidator.sha256(base), MAP_KEY, mapHash(config)));
		}
		catch (FieldValueException ex) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, switch (ex.kind()) {
				case MISSING_REQUIRED -> "Faltan datos para diligenciar el formato: " + String.join(", ", ex.fields()) + ".";
				case DOES_NOT_FIT -> clinicalDoesNotFit(config, ex.fields())
						? "La explicación breve no cabe en el formato; redáctala de nuevo más corta."
						: "Estos datos no caben en su espacio del formato: " + String.join(", ", ex.fields())
								+ ". Abrevie el dato o pida al consultorio ampliar el espacio.";
				case UNSUPPORTED_CHARACTER -> "Estos datos tienen caracteres que el formato no puede imprimir: "
						+ String.join(", ", ex.fields()) + ".";
				case UNKNOWN_KEY -> "El mapa de campos del formato no coincide con los datos del documento.";
			});
		}
		catch (FieldLocationException ex) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
					"El formato no puede diligenciarse: no se encontró un espacio del formato (" + ex.getMessage() + ").");
		}
	}

	/** Whether a value that does not fit is one of the orthodontic clinical data (V20): the dentist rewrites it, nothing is cut. */
	private static boolean clinicalDoesNotFit(FieldMapConfig config, List<String> labels) {
		return config.fields().stream().anyMatch(f -> CLINICAL_KEYS.contains(f.key())
				&& labels.stream().anyMatch(l -> bare(l).equals(bare(f.label()))));
	}

	private static String bare(String label) {
		return label == null ? "" : label.strip().replaceAll(":$", "").strip();
	}

	/** Whether the map of a format declares the five orthodontic clinical data: only then is V20 applied to its documents. */
	static boolean declaresClinicalValues(FieldMapConfig config) {
		return config.fields().stream().map(FieldSpec::key).toList().containsAll(CLINICAL_KEYS);
	}

	/** Values the system provides: patient and professional data from the frozen snapshot, signers from the participants. */
	Map<String, String> automaticValues(FieldMapConfig config, Map<String, String> snapshot, VerifiedProfessional professional,
			List<ParticipantRow> participants) {
		ParticipantRow patientSlot = slot(participants, "patient");
		ParticipantRow professionalSlot = slot(participants, "professional");
		ParticipantRow witness = slot(participants, "witness");
		Map<String, String> out = new LinkedHashMap<>();
		for (FieldSpec f : config.fields()) {
			String key = f.key();
			String value = switch (key) {
				case "patient.name" -> snapshot.get("patient_name");
				case "patient.document" -> snapshot.get("patient_document");
				case "patient.age" -> snapshot.get("patient_age");
				case "patient.phone" -> snapshot.get("patient_phone");
				// The professional's identity is never typed or read from a draft value: it is the verified profile that the
				// issuing freezes in the document's professional snapshot (same source, same transaction).
				case "professional.name", "sign.professional.name" -> professional == null ? null : professional.fullName();
				case "professional.registry", "sign.professional.registry" -> professional == null ? null : professional.licenseNumber();
				case "professional.specialty" -> professional == null ? null : professional.specialty();
				case "professional.title" -> professional == null ? null : professional.title();
				// The declaration «Yo, …, identificado(a) con documento de identidad N.° …» is made by whoever signs on the patient's
				// side: the patient when an adult, the registered legal representative when a minor. Verified participant records only.
				case "declarant.name" -> patientSlot == null ? null : patientSlot.fullName();
				case "declarant.document" -> patientSlot == null || patientSlot.documentNumber() == null || patientSlot.documentNumber().isBlank()
						? null : patientSlot.documentNumber();
				case "sign.patient.name" -> patientSlot == null ? null : patientSlot.fullName();
				case "sign.patient.document" -> patientSlot == null ? null : documentOf(patientSlot);
				case "sign.witness.name" -> witness == null ? null : witness.fullName();
				case "sign.witness.document" -> witness == null ? null : documentOf(witness);
				// the free text of an "other" option is what the dentist typed and confirmed (stored under its dotted key)
				case "record.number" -> snapshot.get("record_number");
				case "document.date" -> dayMonthYear(snapshot.get("document_date"));
				// V20: printed from the snapshot frozen with the document (the caller merges it into the values), never from the record
				case "orthodontic_diagnosis", "skeletal_class", "molar_class", "involved_teeth", "estimated_treatment_time" -> snapshot.get(key);
				default -> key.startsWith(SelectionRules.PREFIX) ? snapshot.get(key)
						: key.startsWith("sign.") && key.endsWith(".date") ? null : snapshot.get(key.replace('.', '_'));
			};
			if (value != null && !value.isBlank()) {
				out.put(key, value);
			}
		}
		return out;
	}

	private static String dayMonthYear(String isoDate) {
		return isoDate == null || isoDate.isBlank() ? null : DATE.format(java.time.LocalDate.parse(isoDate));
	}

	/**
	 * Draft keys whose captured value reaches the paper through this map. Anything else is stored but never printed. Signature
	 * column and declarant data come from the registered participants, not from the draft.
	 */
	static java.util.Set<String> printedDraftKeys(FieldMapConfig config) {
		java.util.Set<String> printed = new java.util.HashSet<>();
		for (FieldSpec f : config.fields()) {
			String key = f.key();
			switch (key) {
				case "professional.name", "sign.professional.name" -> printed.add("dentist_name");
				case "professional.registry", "sign.professional.registry" -> printed.add("dentist_license");
				case "professional.specialty" -> printed.add("professional_specialty");
				case "professional.title" -> printed.add("professional_title");
				default -> {
					if (!key.startsWith("sign.") && !key.startsWith("declarant.")) {
						printed.add(key.replace('.', '_'));
					}
				}
			}
		}
		return printed;
	}

	private static String documentOf(ParticipantRow p) {
		if (p.documentNumber() == null || p.documentNumber().isBlank()) {
			return null;
		}
		return (p.documentType() == null ? "" : p.documentType() + " ") + p.documentNumber();
	}

	static String slotOf(String role) {
		return switch (role) {
			case "PATIENT", "LEGAL_REPRESENTATIVE" -> "patient";
			case "DENTIST", "ORTHODONTIST" -> "professional";
			case "WITNESS" -> "witness";
			default -> null;
		};
	}

	private static ParticipantRow slot(List<ParticipantRow> participants, String slot) {
		if ("patient".equals(slot)) { // a minor's column is signed by the legal representative, never by the child
			for (ParticipantRow p : participants) {
				if ("LEGAL_REPRESENTATIVE".equals(p.role())) {
					return p;
				}
			}
		}
		return participants.stream().filter(p -> slot.equals(slotOf(p.role()))).findFirst().orElse(null);
	}

	private static FieldMapConfig relaxed(FieldMapConfig c) {
		List<FieldSpec> fields = c.fields().stream().map(f -> new FieldSpec(f.key(), f.label(), f.section(), f.column(),
				f.occurrence(), f.participant(), f.source(), false)).toList();
		return new FieldMapConfig(c.sections(), c.columns(), fields, c.signatures(), c.selections());
	}

	// ---- signed ----------------------------------------------------------------------------------------------------

	/**
	 * The issued PDF plus each signer's signature in their own area and the date of their signature. The issued bytes are
	 * kept as they are: only the signature images and the signing dates are added.
	 */
	byte[] signed(FieldMapConfig config, byte[] issuedPdf, List<ParticipantRow> participants, List<EvidenceRow> evidence,
			Function<UUID, byte[]> strokeOf) {
		assertSameMap(config, issuedPdf);
		Map<UUID, ParticipantRow> byId = new LinkedHashMap<>();
		participants.forEach(p -> byId.put(p.id(), p));
		Map<String, byte[]> strokes = new LinkedHashMap<>();
		Map<String, List<String>> marks = new LinkedHashMap<>();
		Map<String, String> dates = new LinkedHashMap<>();
		ZoneId zone = this.zone.get();
		List<EvidenceRow> ordered = new ArrayList<>(evidence);
		ordered.sort(java.util.Comparator.comparingInt(e -> byId.get(e.participantId()) != null
				&& "LEGAL_REPRESENTATIVE".equals(byId.get(e.participantId()).role()) ? 0 : 1));
		for (EvidenceRow e : ordered) {
			ParticipantRow p = byId.get(e.participantId());
			String slot = p == null ? null : slotOf(p.role());
			if (slot == null) {
				continue;
			}
			byte[] png = e.strokeFileId() == null ? null : strokeOf.apply(e.strokeFileId());
			if (png != null && png.length > 0) {
				strokes.putIfAbsent("signature." + slot, png);
			}
			else if (!strokes.containsKey("signature." + slot)) {
				// signed from an authenticated session without drawing: the area says so instead of staying blank
				marks.putIfAbsent("signature." + slot, List.of("Firma electrónica autenticada", MARK_STAMP.format(e.signedAt().atZoneSameInstant(zone))));
			}
			dates.putIfAbsent("sign." + slot + ".date", DATE.format(e.signedAt().atZoneSameInstant(zone)));
		}
		try {
			byte[] withDates = issuedPdf;
			List<FieldSpec> dateFields = config.fields().stream().filter(f -> dates.containsKey(f.key())).toList();
			if (!dateFields.isEmpty()) {
				FieldMapConfig onlyDates = new FieldMapConfig(config.sections(), config.columns(), dateFields, List.of());
				Map<String, String> values = new LinkedHashMap<>();
				dateFields.forEach(f -> values.put(f.key(), dates.get(f.key())));
				withDates = filler.fill(issuedPdf, onlyDates, values).pdf();
			}
			byte[] signedPdf = filler.sign(withDates, config, strokes, marks).pdf();
			return keepProvenance(signedPdf, provenance(issuedPdf));
		}
		catch (FieldValueException | FieldLocationException ex) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
					"No fue posible ubicar las firmas en el formato. Pida al consultorio revisar el espacio de firma.");
		}
	}

	// ---- PDF metadata and preview banner ---------------------------------------------------------------------------

	private static byte[] mark(byte[] pdf, String traceability, boolean preview, Map<String, String> provenance) {
		try (PDDocument doc = Loader.loadPDF(pdf)) {
			var info = doc.getDocumentInformation();
			info.setCustomMetadataValue(MARKER_KEY, MARKER);
			provenance.forEach(info::setCustomMetadataValue);
			if (traceability != null) {
				info.setSubject(traceability);
			}
			if (preview) {
				banner(doc, "VISTA PREVIA - no es el documento emitido");
			}
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			doc.save(out);
			return out.toByteArray();
		}
		catch (IOException ex) {
			throw new java.io.UncheckedIOException(ex);
		}
	}

	/** The signed PDF keeps the provenance of the issued one. */
	private static byte[] keepProvenance(byte[] signedPdf, Map<String, String> provenance) {
		return mark(signedPdf, null, false, provenance);
	}

	/** Small notice in the top margin of every page of a preview; the issued document never carries it. */
	private static void banner(PDDocument doc, String text) throws IOException {
		try (InputStream ttf = FidelityPdfService.class.getResourceAsStream("/fonts/LiberationSans-Regular.ttf")) {
			PDType0Font font = PDType0Font.load(doc, ttf, true);
			for (PDPage page : doc.getPages()) {
				try (PDPageContentStream cs = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true)) {
					cs.beginText();
					cs.setFont(font, 8f);
					cs.setNonStrokingColor(0.7f, 0f, 0f);
					cs.newLineAtOffset(28f, page.getMediaBox().getHeight() - 16f);
					cs.showText(text);
					cs.endText();
				}
			}
		}
	}
}
