package com.sonrisa.documents.fidelity;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.documents.fidelity.TemplateFidelityRepository.Row;
import com.sonrisa.documents.fidelity.TemplateFidelityRepository.VersionLock;
import com.sonrisa.documents.importer.DocxPackageValidator;
import com.sonrisa.documents.overlay.FieldFiller;
import com.sonrisa.documents.overlay.FieldLocationException;
import com.sonrisa.documents.overlay.FieldMapConfig;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.StoredFile;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * V18: the field map and the base PDF belong to a template VERSION. They are attached while the version is a draft or in
 * review (the map is checked against the very PDF it will be drawn on), they are frozen by the first approval, and from then on
 * every issuing reads exactly those assets: the base PDF is never regenerated and no global map is consulted.
 *
 * <p>Versions created before V18 have no assets row. They keep working through the transitional {@link FieldMapProvider}
 * directory (state {@code LEGACY}); their documents are untouched.
 */
@Service
public class TemplateFidelityService {

	public static final String MANAGE = "template:manage";

	/** The assets as the issuing flow uses them. {@code persisted} false = transitional directory map + a fresh conversion. */
	public record FidelityAssets(UUID versionId, FieldMapConfig config, String mapSha256, byte[] basePdf, String basePdfSha256,
			String originalSha256, boolean persisted) {
	}

	/** What the template screen shows; never any file content. */
	public record AssetsView(String state, String fieldmapSha256, String basePdfSha256, Long basePdfSize, String originalSha256,
			String converter, Instant attachedAt, String attachedByName, boolean frozen, int fields, int signatures, int selections) {
	}

	public record Check(String name, boolean ok, String detail) {
	}

	public record Verification(boolean ok, List<Check> checks) {
	}

	private final TemplateFidelityRepository repository;
	private final FieldMapProvider legacyMaps;
	private final BasePdfProvider basePdfs;
	private final FieldFiller filler;
	private final FileService files;
	private final AuditService audit;
	private final JsonMapper json;
	private final TransactionTemplate tx;

	TemplateFidelityService(TemplateFidelityRepository repository, FieldMapProvider legacyMaps, BasePdfProvider basePdfs,
			FieldFiller filler, FileService files, AuditService audit, JsonMapper json, PlatformTransactionManager transactionManager) {
		this.repository = repository;
		this.legacyMaps = legacyMaps;
		this.basePdfs = basePdfs;
		this.filler = filler;
		this.files = files;
		this.audit = audit;
		this.json = json;
		this.tx = new TransactionTemplate(transactionManager);
	}

	/** SHA-256 of the canonical JSON of a map: the same hash the issued PDFs record. */
	public String mapHash(FieldMapConfig config) {
		return DocxPackageValidator.sha256(json.writeValueAsString(config).getBytes(StandardCharsets.UTF_8));
	}

	// ---- reading ---------------------------------------------------------------------------------------------------

	/** The map of a version: its persisted one (hash re-checked), else the transitional directory's, else none. */
	public Optional<FieldMapConfig> mapOf(UUID versionId, String templateCode, boolean hasOriginal) {
		Optional<Row> row = repository.find(versionId);
		if (row.isPresent()) {
			return Optional.of(parseVerified(row.get()));
		}
		return hasOriginal ? legacyMaps.forTemplate(templateCode) : Optional.empty();
	}

	/** Hash of the persisted base PDF, when the version has persisted assets. */
	/** Geometry of every signature area of a persisted map on its base PDF; never throws on a bad area. */
	public List<com.sonrisa.documents.overlay.SignatureAssessment> assessSignatures(FidelityAssets assets) {
		return filler.assessSignatures(assets.basePdf(), assets.config());
	}

	public Optional<String> persistedBaseSha(UUID versionId) {
		return repository.find(versionId).map(Row::basePdfSha256);
	}

	public Optional<String> persistedMapSha(UUID versionId) {
		return repository.find(versionId).map(Row::fieldmapSha256);
	}

	/** Everything needed to issue or preview: map + base PDF of the version, all integrity-checked. */
	public Optional<FidelityAssets> assetsOf(UUID versionId, String templateCode, UUID originalFileId, Function<UUID, byte[]> reader) {
		if (originalFileId == null) {
			return Optional.empty();
		}
		Optional<Row> row = repository.find(versionId);
		if (row.isPresent()) {
			Row r = row.get();
			FieldMapConfig config = parseVerified(r);
			byte[] base = reader.apply(r.basePdfFileId());
			if (!DocxPackageValidator.sha256(base).equals(r.basePdfSha256())) {
				throw integrity("El PDF base guardado de esta versión del formato no coincide con su huella. No se puede emitir.");
			}
			return Optional.of(new FidelityAssets(versionId, config, r.fieldmapSha256(), base, r.basePdfSha256(), r.originalSha256(), true));
		}
		Optional<FieldMapConfig> legacy = legacyMaps.forTemplate(templateCode);
		if (legacy.isEmpty()) {
			return Optional.empty();
		}
		byte[] docx = reader.apply(originalFileId);
		byte[] base = basePdfs.basePdf(docx);
		return Optional.of(new FidelityAssets(versionId, legacy.get(), mapHash(legacy.get()), base, DocxPackageValidator.sha256(base),
				DocxPackageValidator.sha256(docx), false));
	}

	public AssetsView view(UUID versionId, String templateCode, boolean hasOriginal, boolean frozen) {
		Optional<Row> row = repository.find(versionId);
		if (row.isPresent()) {
			Row r = row.get();
			FieldMapConfig c = parse(r.fieldmapJson());
			return new AssetsView("PERSISTED", r.fieldmapSha256(), r.basePdfSha256(), r.basePdfSize(), r.originalSha256(), r.converter(),
					r.createdAt().toInstant(), r.createdByName(), frozen, c.fields().size(), c.signatures().size(), c.selections().size());
		}
		Optional<FieldMapConfig> legacy = hasOriginal ? legacyMaps.forTemplate(templateCode) : Optional.empty();
		return legacy.map(c -> new AssetsView("LEGACY", mapHash(c), null, null, null, null, null, null, frozen, c.fields().size(),
				c.signatures().size(), c.selections().size()))
				.orElseGet(() -> new AssetsView("NONE", null, null, null, null, null, null, null, frozen, 0, 0, 0));
	}

	/** The stored map exactly as persisted (for download), hash-checked. */
	public String storedMapJson(UUID versionId) {
		Row r = repository.find(versionId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Esta versión no tiene mapa guardado."));
		parseVerified(r);
		return json.writeValueAsString(parse(r.fieldmapJson()));
	}

	public UUID storedBasePdfFile(UUID versionId) {
		return repository.find(versionId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Esta versión no tiene PDF base guardado."))
				.basePdfFileId();
	}

	// ---- attaching -------------------------------------------------------------------------------------------------

	/**
	 * Builds the base PDF from the version's own DOCX, checks that the whole map is locatable on it and stores both, all or
	 * nothing. Only for versions never approved; replacing the assets of a draft is allowed, after approval a new version is needed.
	 */
	public void attach(SonrisaUserDetails actor, UUID templateId, UUID versionId, JsonNode mapJson, Function<UUID, byte[]> reader) {
		VersionLock probe = repository.version(versionId).filter(v -> v.templateId().equals(templateId))
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La versión de la plantilla no existe."));
		requireOpen(probe);
		FieldMapConfig config = parseUploaded(mapJson);
		byte[] docx = reader.apply(probe.originalFileId());
		if (!DocxPackageValidator.sha256(docx).equals(probe.originalSha256())) {
			throw integrity("El DOCX original guardado de esta versión no coincide con su huella.");
		}
		byte[] base;
		try {
			base = basePdfs.basePdf(docx);
		}
		catch (IllegalStateException ex) {
			rejected(actor, templateId, versionId, "CONVERSION_FAILED");
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "No fue posible convertir el DOCX original a PDF para esta versión.");
		}
		try {
			filler.locate(base, config);
			filler.locateSelections(base, config);
			filler.locateSignatures(base, config);
		}
		catch (FieldLocationException ex) {
			rejected(actor, templateId, versionId, "MAP_NOT_LOCATABLE");
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
					"El mapa no coincide con el PDF de esta versión: " + ex.getMessage());
		}
		String canonical = json.writeValueAsString(config);
		String mapSha = DocxPackageValidator.sha256(canonical.getBytes(StandardCharsets.UTF_8));
		String baseSha = DocxPackageValidator.sha256(base);
		tx.executeWithoutResult(status -> {
			VersionLock locked = repository.lockVersion(templateId, versionId)
					.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La versión de la plantilla no existe."));
			requireOpen(locked);
			if (!locked.originalSha256().equals(probe.originalSha256())) {
				throw new ApiException(HttpStatus.CONFLICT, "La versión cambió mientras se procesaba. Intente de nuevo.");
			}
			Optional<Row> previous = repository.find(versionId);
			StoredFile stored = files.store(actor, "base-" + locked.templateCode() + "-v" + locked.versionNo() + ".pdf", "application/pdf",
					FileCategory.CONSENT_TEMPLATE, new ByteArrayInputStream(base), MANAGE);
			previous.ifPresent(p -> repository.delete(versionId));
			repository.insert(versionId, locked.originalSha256(), canonical, mapSha, stored.id(), baseSha, base.length,
					basePdfs.converterName(), actor.id());
			Map<String, Object> details = new java.util.LinkedHashMap<>();
			details.put("templateId", templateId);
			details.put("versionId", versionId);
			details.put("versionNo", locked.versionNo());
			details.put("originalSha256", locked.originalSha256());
			details.put("fieldmapSha256", mapSha);
			details.put("basePdfSha256", baseSha);
			details.put("replaced", previous.isPresent());
			previous.ifPresent(p -> details.put("previousFieldmapSha256", p.fieldmapSha256()));
			audit.record(AuditEventType.TEMPLATE_FIDELITY_ATTACHED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null, details);
		});
	}

	// ---- verifying -------------------------------------------------------------------------------------------------

	/** Recomputes every hash from storage. A version without persisted assets has nothing to verify and is reported as such. */
	public Verification verify(UUID versionId, Function<UUID, byte[]> reader) {
		Optional<Row> row = repository.find(versionId);
		VersionLock version = repository.version(versionId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La versión no existe."));
		List<Check> checks = new ArrayList<>();
		if (row.isEmpty()) {
			checks.add(new Check("Mapa y PDF base", true, "Esta versión no tiene activos guardados (formato estructurado o transitorio)."));
			return new Verification(true, checks);
		}
		Row r = row.get();
		try {
			FieldMapConfig c = parse(r.fieldmapJson());
			boolean ok = mapHash(c).equals(r.fieldmapSha256());
			checks.add(new Check("Mapa", ok, ok ? "La huella del mapa coincide." : "La huella del mapa guardado no coincide."));
		}
		catch (RuntimeException ex) {
			checks.add(new Check("Mapa", false, "El mapa guardado no se puede leer."));
		}
		checks.add(fileCheck("PDF base", r.basePdfFileId(), r.basePdfSha256(), reader));
		if (version.originalFileId() == null) {
			checks.add(new Check("DOCX original", false, "La versión no tiene DOCX original."));
		}
		else {
			Check docx = fileCheck("DOCX original", version.originalFileId(), version.originalSha256(), reader);
			boolean same = r.originalSha256().equals(version.originalSha256());
			checks.add(same ? docx : new Check("DOCX original", false, "El PDF base no proviene del DOCX de esta versión."));
		}
		boolean ok = checks.stream().allMatch(Check::ok);
		return new Verification(ok, checks);
	}

	/** Approval gate: persisted assets that no longer match block the approval (nothing is half published). */
	public void requireIntact(UUID versionId, Function<UUID, byte[]> reader) {
		Verification v = verify(versionId, reader);
		if (!v.ok()) {
			throw integrity("No se puede aprobar: el mapa o el PDF base de esta versión no superan la verificación de integridad ("
					+ v.checks().stream().filter(c -> !c.ok()).map(Check::name).reduce((a, b) -> a + ", " + b).orElse("") + ").");
		}
	}

	public void auditVerified(SonrisaUserDetails actor, UUID templateId, UUID versionId, boolean ok) {
		tx.executeWithoutResult(status -> audit.record(AuditEventType.TEMPLATE_FIDELITY_VERIFIED, ok ? AuditOutcome.SUCCESS : AuditOutcome.FAILURE,
				actor.id(), actor.username(), null, Map.of("templateId", templateId, "versionId", versionId)));
	}

	// ---- helpers ---------------------------------------------------------------------------------------------------

	private Check fileCheck(String name, UUID fileId, String expectedSha, Function<UUID, byte[]> reader) {
		try {
			boolean ok = DocxPackageValidator.sha256(reader.apply(fileId)).equals(expectedSha);
			return new Check(name, ok, ok ? "La huella coincide con el archivo guardado." : "El archivo guardado no coincide con su huella.");
		}
		catch (RuntimeException ex) {
			return new Check(name, false, "El archivo no está disponible o falló su verificación.");
		}
	}

	private void requireOpen(VersionLock v) {
		if (v.approved() || !Set.of("DRAFT", "IN_REVIEW").contains(v.status())) {
			throw new ApiException(HttpStatus.CONFLICT,
					"La versión ya fue aprobada: su mapa y su PDF base son fijos. Suba una versión nueva para cambiarlos.");
		}
		if (v.originalFileId() == null) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "La versión no tiene DOCX original.");
		}
	}

	private FieldMapConfig parseUploaded(JsonNode node) {
		if (node == null || !node.isObject()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El mapa de campos debe ser un objeto JSON.");
		}
		FieldMapConfig config;
		try {
			config = json.treeToValue(node, FieldMapConfig.class);
		}
		catch (RuntimeException ex) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El mapa de campos no es válido: revise su estructura.");
		}
		Set<String> keys = new HashSet<>();
		config.fields().forEach(f -> {
			if (f.key() == null || f.key().isBlank() || f.label() == null || f.label().isBlank() || !keys.add(f.key())) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "Cada campo del mapa necesita una clave única y su rótulo.");
			}
		});
		if (config.fields().isEmpty() && config.signatures().isEmpty() && config.selections().isEmpty()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El mapa no define campos, firmas ni selecciones.");
		}
		return config;
	}

	private FieldMapConfig parse(String jsonText) {
		return json.readValue(jsonText, FieldMapConfig.class);
	}

	private FieldMapConfig parseVerified(Row r) {
		FieldMapConfig config;
		try {
			config = parse(r.fieldmapJson());
		}
		catch (RuntimeException ex) {
			throw integrity("El mapa guardado de esta versión del formato no se puede leer.");
		}
		if (!mapHash(config).equals(r.fieldmapSha256())) {
			throw integrity("El mapa guardado de esta versión del formato no coincide con su huella. No se puede usar.");
		}
		return config;
	}

	private void rejected(SonrisaUserDetails actor, UUID templateId, UUID versionId, String reason) {
		tx.executeWithoutResult(status -> audit.record(AuditEventType.TEMPLATE_FIDELITY_REJECTED, AuditOutcome.FAILURE, actor.id(),
				actor.username(), null, Map.of("templateId", templateId, "versionId", versionId, "reason", reason)));
	}

	private static ApiException integrity(String message) {
		return new ApiException(HttpStatus.CONFLICT, message);
	}
}
