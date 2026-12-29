package com.sonrisa.documents.templates;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.documents.core.DocumentContent;
import com.sonrisa.documents.core.DocumentContent.Block;
import com.sonrisa.documents.core.DocumentContent.Cell;
import com.sonrisa.documents.core.DocumentContent.SignatureBlock;
import com.sonrisa.documents.core.DocumentContent.SignerRole;
import com.sonrisa.documents.core.DocumentContent.TableBlock;
import com.sonrisa.documents.fidelity.TemplateFidelityService;
import com.sonrisa.documents.importer.DetectedField;
import com.sonrisa.documents.importer.DocxImporter;
import com.sonrisa.documents.importer.ImportedImage;
import com.sonrisa.documents.importer.ImportedTemplate;
import com.sonrisa.documents.importer.InvalidDocxException;
import com.sonrisa.documents.templates.TemplateRepository.CatalogRow;
import com.sonrisa.documents.templates.TemplateRepository.FieldRow;
import com.sonrisa.documents.templates.TemplateRepository.RoleRow;
import com.sonrisa.documents.templates.TemplateRepository.TemplateRow;
import com.sonrisa.documents.templates.TemplateRepository.VersionRow;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;
import com.sonrisa.storage.application.FileRejectedException;
import com.sonrisa.storage.application.FileService;
import com.sonrisa.storage.application.VerifiedDownload;
import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.StoredFile;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Template library (RF-051..060): upload of the clinic's DOCX, immutable versions, field and signer definition while
 * a version is a draft, review and approval. The original DOCX is kept untouched with its SHA-256 and the structured
 * content is stored next to it; nothing is ever edited after the version leaves DRAFT.
 */
@Service
public class TemplateService {

	public static final String MANAGE = "template:manage";
	public static final String APPROVE = "template:approve";
	public static final String ISSUE = "document:issue";

	private static final Pattern CODE = Pattern.compile("^[A-Z0-9_]{2,60}$");
	private static final Pattern KEY = Pattern.compile("^[a-z][a-z0-9_]{0,59}$");
	private static final Set<String> CLASSES = Set.of("HISTORY_FORM", "PROCEDURE_CONSENT", "COMPLEMENTARY_AUTH",
			"SPECIAL_PROFILE", "OTHER");
	private static final Set<String> FIELD_TYPES = Set.of("TEXT", "DATE", "SINGLE_CHOICE", "MULTI_CHOICE", "YES_NO", "DECISION");
	private static final Set<String> SOURCES = Set.of("PATIENT", "PROFESSIONAL", "CLINICAL_RECORD", "MANUAL");

	public record NewTemplate(String code, String name, String docClass) {
	}

	public record FieldInput(String key, String label, String type, boolean required, String source, List<String> options,
			String anchor) {
	}

	public record SignerInput(SignerRole role, boolean required) {
	}

	public record FieldView(String key, String label, String type, boolean required, String source, List<String> options,
			String anchor, int position) {
	}

	public record SignerView(String role, boolean required, int position) {
	}

	/** A signing place printed in the template, so the reviewer decides each role explicitly. */
	public record SuggestedSigner(String role, String caption, int places) {
	}

	public record VersionSummary(UUID id, int versionNo, String status, String originalSha256, String contentSha256,
			java.time.Instant uploadedAt, java.time.Instant approvedAt, String approvedByName, java.time.LocalDate validFrom,
			java.time.LocalDate validUntil) {
	}

	public record TemplateDetail(UUID id, String code, String name, String docClass, boolean active,
			List<VersionSummary> versions) {
	}

	public record VersionDetail(UUID templateId, String templateCode, String templateName, VersionSummary version,
			boolean contentIntact, boolean hasSessionControls, JsonNode content, List<FieldView> fields,
			List<SignerView> signers, List<SuggestedSigner> suggestedSigners, TemplateFidelityService.AssetsView fidelity) {
	}

	public record CatalogEntry(UUID id, String code, String name, String docClass, boolean active, UUID currentVersionId,
			Integer currentVersionNo, java.time.Instant approvedAt, UUID latestVersionId, Integer latestVersionNo,
			String latestStatus, String linkScope, boolean itemRequired) {
	}

	private final TemplateRepository repository;
	private final FileService files;
	private final AuditService audit;
	private final FieldManifest manifest;
	private final JsonMapper json;
	private final DocxImporter importer = new DocxImporter();
	private final TransactionTemplate tx;
	private final TransactionTemplate independentTx;
	private final TemplateFidelityService fidelity;
	private final com.sonrisa.clinic.application.ClinicService clinic;

	TemplateService(TemplateRepository repository, FileService files, AuditService audit, FieldManifest manifest,
			JsonMapper json, PlatformTransactionManager transactionManager, TemplateFidelityService fidelity,
			com.sonrisa.clinic.application.ClinicService clinic) {
		this.clinic = clinic;
		this.fidelity = fidelity;
		this.repository = repository;
		this.files = files;
		this.audit = audit;
		this.manifest = manifest;
		this.json = json;
		this.tx = new TransactionTemplate(transactionManager);
		this.independentTx = new TransactionTemplate(transactionManager);
		this.independentTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	// ---- reading ---------------------------------------------------------------------------------------------------

	public List<CatalogEntry> catalog(SonrisaUserDetails actor) {
		requireAny(actor, MANAGE, ISSUE);
		boolean manager = has(actor, MANAGE);
		return repository.catalog().stream()
				// Whoever only issues documents sees templates that have an approved version.
				.filter(row -> manager || row.currentVersionId() != null)
				.map(TemplateService::entry).toList();
	}

	public TemplateDetail template(SonrisaUserDetails actor, UUID id) {
		requirePermission(actor, MANAGE);
		TemplateRow row = repository.findTemplate(id).orElseThrow(TemplateService::templateNotFound);
		return new TemplateDetail(row.id(), row.code(), row.name(), row.docClass(), row.active(),
				repository.versions(id).stream().map(TemplateService::summary).toList());
	}

	/** Managers see any version; whoever only issues documents sees the CURRENT one. */
	public VersionDetail version(SonrisaUserDetails actor, UUID templateId, UUID versionId) {
		requireAny(actor, MANAGE, ISSUE);
		TemplateRow template = repository.findTemplate(templateId).orElseThrow(TemplateService::templateNotFound);
		VersionRow version = versionOf(templateId, versionId);
		if (!has(actor, MANAGE) && !"CURRENT".equals(version.status())) {
			throw templateNotFound();
		}
		String contentJson = repository.contentJson(versionId);
		StoredTemplateContent stored = parse(contentJson);
		List<FieldView> fields = repository.fields(versionId).stream().map(this::fieldView).toList();
		List<SignerView> signers = repository.roles(versionId).stream()
				.map(r -> new SignerView(r.role(), r.required(), r.position())).toList();
		return new VersionDetail(template.id(), template.code(), template.name(), summary(version),
				repository.contentHashMatches(versionId), stored.hasSessionControls(), json.readTree(contentJson), fields,
				signers, suggestedSigners(stored.content()),
				fidelity.view(versionId, template.code(), version.originalFileId() != null, version.approvedAt() != null));
	}

	/** Keys of the newest version older than {@code before} (or the newest one), by normalized label, for a stable re-import. */
	private Map<String, List<String>> priorKeys(UUID templateId, Integer before) {
		Map<String, List<String>> result = new LinkedHashMap<>();
		repository.versions(templateId).stream().filter(v -> before == null || v.versionNo() < before).findFirst()
				.ifPresent(v -> repository.fields(v.id()).forEach(f -> {
					String label = f.anchor() != null && !f.anchor().isBlank() ? f.anchor() : f.label();
					List<String> keys = result.computeIfAbsent(DocxImporter.normalizeLabel(label),
							k -> new ArrayList<>());
					if (!keys.contains(f.key())) {
						keys.add(f.key());
					}
				}));
		return result;
	}

	public record ImportReviewView(com.sonrisa.documents.importer.ImportReview review,
			List<com.sonrisa.documents.overlay.SignatureAssessment> pdfSignatures, boolean pdfMeasured) {
	}

	/**
	 * What the importer recognised and what it only suggests, recomputed from the stored original (deterministic, nothing
	 * persisted, no migration). Includes the PDF geometry of each signature area when the version has a persisted map.
	 */
	public ImportReviewView importReview(SonrisaUserDetails actor, UUID templateId, UUID versionId) {
		requirePermission(actor, MANAGE);
		TemplateRow template = repository.findTemplate(templateId).orElseThrow(TemplateService::templateNotFound);
		VersionRow version = versionOf(templateId, versionId);
		if (version.originalFileId() == null) {
			throw new ApiException(HttpStatus.NOT_FOUND, "Esta versión no conserva el documento original.");
		}
		ImportedTemplate imported = importOrReject(actor, readStored(actor, version.originalFileId()),
				priorKeys(templateId, version.versionNo()));
		List<com.sonrisa.documents.overlay.SignatureAssessment> pdf = List.of();
		boolean measured = false;
		try {
			var assets = fidelity.assetsOf(versionId, template.code(), version.originalFileId(), id -> readStored(actor, id));
			if (assets.isPresent() && assets.get().persisted()) {
				pdf = fidelity.assessSignatures(assets.get());
				measured = true;
			}
		}
		catch (RuntimeException ex) {
			// A version whose map or base PDF cannot be read simply has no measured geometry; the DOCX estimate remains.
			pdf = List.of();
		}
		return new ImportReviewView(imported.review(), pdf, measured);
	}

	private byte[] readStored(SonrisaUserDetails actor, UUID fileId) {
		try (VerifiedDownload download = files.open(actor, fileId, MANAGE)) {
			java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
			download.writeTo(out);
			return out.toByteArray();
		}
		catch (java.io.IOException ex) {
			throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "No fue posible leer un archivo de la plantilla.");
		}
	}

	/** V18: attaches (or replaces, while the version was never approved) the field map; builds and stores the base PDF of this version. */
	public VersionDetail attachFieldMap(SonrisaUserDetails actor, UUID templateId, UUID versionId, JsonNode map) {
		requirePermission(actor, MANAGE);
		versionOf(templateId, versionId);
		fidelity.attach(actor, templateId, versionId, map, id -> readStored(actor, id));
		return version(actor, templateId, versionId);
	}

	public TemplateFidelityService.Verification verifyAssets(SonrisaUserDetails actor, UUID templateId, UUID versionId) {
		requirePermission(actor, MANAGE);
		versionOf(templateId, versionId);
		TemplateFidelityService.Verification result = fidelity.verify(versionId, id -> readStored(actor, id));
		fidelity.auditVerified(actor, templateId, versionId, result.ok());
		return result;
	}

	public String storedMap(SonrisaUserDetails actor, UUID templateId, UUID versionId) {
		requirePermission(actor, MANAGE);
		versionOf(templateId, versionId);
		return fidelity.storedMapJson(versionId);
	}

	public VerifiedDownload storedBasePdf(SonrisaUserDetails actor, UUID templateId, UUID versionId) {
		requirePermission(actor, MANAGE);
		versionOf(templateId, versionId);
		return files.open(actor, fidelity.storedBasePdfFile(versionId), MANAGE);
	}

	/** Streams the untouched original after verifying its stored hash; audited. */
	public VerifiedDownload original(SonrisaUserDetails actor, UUID templateId, UUID versionId) {
		requirePermission(actor, MANAGE);
		VersionRow version = versionOf(templateId, versionId);
		VerifiedDownload download = files.open(actor, version.originalFileId(), MANAGE);
		tx.executeWithoutResult(status -> audit.record(AuditEventType.TEMPLATE_ORIGINAL_DOWNLOADED, AuditOutcome.SUCCESS,
				actor.id(), actor.username(), null, Map.of("templateId", templateId, "versionId", versionId)));
		return download;
	}

	// ---- upload ----------------------------------------------------------------------------------------------------

	/** Creates a template with its first version, or a new version when {@code templateId} is given. */
	public VersionDetail upload(SonrisaUserDetails actor, UUID templateId, NewTemplate meta, String originalName,
			byte[] bytes) {
		requirePermission(actor, MANAGE);
		TemplateRow existing = null;
		if (templateId != null) {
			existing = repository.findTemplate(templateId).orElseThrow(TemplateService::templateNotFound);
		}
		else {
			validateNew(meta);
		}
		ImportedTemplate imported = importOrReject(actor, bytes, existing != null ? priorKeys(existing.id(), null) : Map.of());
		UUID versionId = UUID.randomUUID();
		UUID targetTemplate = existing != null ? existing.id() : UUID.randomUUID();
		try {
			tx.executeWithoutResult(status -> {
				if (templateId == null) {
					if (repository.codeExists(meta.code())) {
						throw new ApiException(HttpStatus.CONFLICT, "Ya existe una plantilla con ese código.");
					}
					repository.insertTemplate(targetTemplate, meta.code(), meta.name().strip(), meta.docClass(), actor.id());
				}
				StoredFile original = storeOriginal(actor, originalName, bytes);
				Map<String, StoredTemplateContent.StoredImage> images = new LinkedHashMap<>();
				for (ImportedImage image : imported.images().values()) {
					StoredFile stored = files.store(actor, image.ref() + extensionOf(image.contentType()), image.contentType(),
							FileCategory.CONSENT_TEMPLATE, new java.io.ByteArrayInputStream(image.bytes()), MANAGE);
					images.put(image.ref(), new StoredTemplateContent.StoredImage(stored.id(), image.contentType(), stored.sha256()));
				}
				StoredTemplateContent content = new StoredTemplateContent(StoredTemplateContent.CURRENT_SCHEMA,
						imported.content(), images, imported.hasSessionControls());
				int versionNo = repository.nextVersionNo(targetTemplate);
				repository.insertVersion(versionId, targetTemplate, versionNo, original.id(), original.sha256(),
						json.writeValueAsString(content), actor.id());
				int position = 0;
				// A date blank the manifest does not know ("Fecha de ingreso") is still a date, not free text.
				Map<String, String> detectedTypes = new java.util.HashMap<>();
				imported.review().fields().forEach(f -> detectedTypes.put(f.key(), f.type()));
				for (DetectedField detected : imported.fields()) {
					var entry = manifest.byKey(detected.key());
					repository.insertField(versionId, detected.key(), truncate(detected.label(), 200),
							entry.map(FieldManifest.Entry::type).orElse(detectedTypes.getOrDefault(detected.key(), "TEXT")), false,
							entry.map(FieldManifest.Entry::source).orElse("MANUAL"), null, truncate(detected.label(), 200),
							position++);
				}
				audit.record(AuditEventType.TEMPLATE_UPLOADED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
						Map.of("templateId", targetTemplate, "versionId", versionId, "versionNo", versionNo,
								"originalSha256", original.sha256(), "fieldsDetected", imported.fields().size()));
			});
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, "Otra carga de esta plantilla se está procesando. Intente de nuevo.");
		}
		catch (FileRejectedException ex) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "El archivo no fue aceptado como documento Word (.docx).");
		}
		return version(actor, targetTemplate, versionId);
	}

	// ---- draft editing ---------------------------------------------------------------------------------------------

	public VersionDetail replaceFields(SonrisaUserDetails actor, UUID templateId, UUID versionId, List<FieldInput> input) {
		requirePermission(actor, MANAGE);
		VersionRow version = requireStatus(templateId, versionId, "DRAFT");
		List<FieldInput> fields = validateFields(input);
		tx.executeWithoutResult(status -> {
			repository.deleteFields(version.id());
			int position = 0;
			for (FieldInput f : fields) {
				repository.insertField(version.id(), f.key(), f.label().strip(), f.type(), f.required(), f.source(),
						f.options() == null || f.options().isEmpty() ? null : json.writeValueAsString(f.options()),
						f.anchor() == null ? null : truncate(f.anchor().strip(), 200), position++);
			}
			audit.record(AuditEventType.TEMPLATE_DRAFT_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("templateId", templateId, "versionId", versionId, "part", "fields", "count", fields.size()));
		});
		return version(actor, templateId, versionId);
	}

	/** Defines which roles sign and whether each is required; nothing is decided on the clinic's behalf. */
	public VersionDetail replaceSigners(SonrisaUserDetails actor, UUID templateId, UUID versionId, List<SignerInput> input) {
		requirePermission(actor, MANAGE);
		VersionRow version = requireStatus(templateId, versionId, "DRAFT");
		Set<SignerRole> seen = new TreeSet<>();
		for (SignerInput s : input == null ? List.<SignerInput>of() : input) {
			if (s == null || s.role() == null || !seen.add(s.role())) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "Cada rol de firmante debe indicarse una sola vez.");
			}
		}
		tx.executeWithoutResult(status -> {
			repository.deleteRoles(version.id());
			int position = 0;
			for (SignerInput s : input) {
				repository.insertRole(version.id(), s.role().name(), s.required(), position++);
			}
			audit.record(AuditEventType.TEMPLATE_DRAFT_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("templateId", templateId, "versionId", versionId, "part", "signers", "count", input.size()));
		});
		return version(actor, templateId, versionId);
	}

	// ---- review workflow -------------------------------------------------------------------------------------------

	public VersionDetail submit(SonrisaUserDetails actor, UUID templateId, UUID versionId) {
		requirePermission(actor, MANAGE);
		requireStatus(templateId, versionId, "DRAFT");
		transition(actor, templateId, versionId, "IN_REVIEW", AuditEventType.TEMPLATE_VERSION_SUBMITTED, Map.of());
		return version(actor, templateId, versionId);
	}

	public VersionDetail returnToDraft(SonrisaUserDetails actor, UUID templateId, UUID versionId, String reason) {
		requirePermission(actor, APPROVE);
		requireStatus(templateId, versionId, "IN_REVIEW");
		if (reason == null || reason.isBlank()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique el motivo de la devolución.");
		}
		transition(actor, templateId, versionId, "DRAFT", AuditEventType.TEMPLATE_VERSION_RETURNED, Map.of("reasonGiven", true));
		return version(actor, templateId, versionId);
	}

	/**
	 * Approves a version in review: it becomes the single CURRENT one and the previous one is retired. The reviewer
	 * must confirm the signer matrix explicitly and every signing place printed in the template needs a decided role.
	 */
	public VersionDetail approve(SonrisaUserDetails actor, UUID templateId, UUID versionId, boolean signersConfirmed,
			java.time.LocalDate validFrom, java.time.LocalDate validUntil) {
		requirePermission(actor, APPROVE);
		checkValidity(validFrom, validUntil);
		VersionRow version = requireStatus(templateId, versionId, "IN_REVIEW");
		if (!signersConfirmed) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Debe confirmar la lista de firmantes antes de aprobar.");
		}
		Set<String> decided = new TreeSet<>();
		repository.roles(versionId).forEach(r -> decided.add(r.role()));
		List<String> undecided = suggestedSigners(parse(repository.contentJson(versionId)).content()).stream()
				.map(SuggestedSigner::role).filter(role -> !decided.contains(role)).distinct().toList();
		if (!undecided.isEmpty()) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
					"Hay lugares de firma sin rol definido: " + String.join(", ", undecided) + ".");
		}
		if (decided.isEmpty()) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
					"La versión no tiene firmantes: devuélvela a borrador y agrega quién firma.");
		}
		requireAreasForRequiredSigners(templateId, version);
		fidelity.requireIntact(versionId, id -> readStored(actor, id));
		tx.executeWithoutResult(status -> {
			repository.currentVersion(templateId).ifPresent(previous -> repository.setStatus(previous.id(), "INACTIVE"));
			repository.approve(version.id(), actor.id(), validFrom, validUntil);
			audit.record(AuditEventType.TEMPLATE_VERSION_APPROVED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("templateId", templateId, "versionId", versionId, "versionNo", version.versionNo(),
							"contentSha256", version.contentSha256()));
		});
		return version(actor, templateId, versionId);
	}

	/** A required signer needs a signature area of their own; otherwise the version cannot be approved. */
	private void requireAreasForRequiredSigners(UUID templateId, VersionRow version) {
		var map = version.originalFileId() == null ? java.util.Optional.<com.sonrisa.documents.overlay.FieldMapConfig>empty()
				: fidelity.mapOf(version.id(), repository.findTemplate(templateId).orElseThrow(TemplateService::templateNotFound).code(), true);
		Set<String> areas = SignatureAreaPolicy.rolesWithArea(parse(repository.contentJson(version.id())).content(), map);
		List<String> required = repository.roles(version.id()).stream().filter(r -> r.required()).map(r -> r.role()).toList();
		List<String> missing = SignatureAreaPolicy.withoutArea(required, areas);
		if (!missing.isEmpty()) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, SignatureAreaPolicy.message(missing));
		}
	}


	/** Brings a retired, previously approved version back as the CURRENT one; the version now in force is retired. */
	public VersionDetail reactivate(SonrisaUserDetails actor, UUID templateId, UUID versionId) {
		requirePermission(actor, APPROVE);
		VersionRow version = requireStatus(templateId, versionId, "INACTIVE");
		if (version.approvedAt() == null) {
			throw new ApiException(HttpStatus.CONFLICT, "Solo puede reactivarse una versión que fue aprobada.");
		}
		tx.executeWithoutResult(status -> {
			repository.currentVersion(templateId).ifPresent(previous -> repository.setStatus(previous.id(), "INACTIVE"));
			repository.setStatus(versionId, "CURRENT");
			audit.record(AuditEventType.TEMPLATE_VERSION_REACTIVATED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					Map.of("templateId", templateId, "versionId", versionId, "versionNo", version.versionNo()));
		});
		return version(actor, templateId, versionId);
	}

	/** Activates or deactivates a whole template (RF-059); issued documents and their versions are not touched. */
	public TemplateDetail setTemplateActive(SonrisaUserDetails actor, UUID templateId, boolean active) {
		requirePermission(actor, APPROVE);
		TemplateRow row = repository.findTemplate(templateId).orElseThrow(TemplateService::templateNotFound);
		if (row.active() != active) {
			tx.executeWithoutResult(status -> {
				repository.setTemplateActive(templateId, active);
				audit.record(AuditEventType.TEMPLATE_ACTIVATION_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
						Map.of("templateId", templateId, "active", active));
			});
		}
		return template(actor, templateId);
	}

	private void checkValidity(java.time.LocalDate from, java.time.LocalDate until) {
		if (from != null && until != null && until.isBefore(from)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La vigencia termina antes de empezar.");
		}
		if (until != null && until.isBefore(clinic.today())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La vigencia ya terminó; indique una fecha futura.");
		}
	}

	public VersionDetail deactivate(SonrisaUserDetails actor, UUID templateId, UUID versionId) {
		requirePermission(actor, APPROVE);
		requireStatus(templateId, versionId, "CURRENT");
		transition(actor, templateId, versionId, "INACTIVE", AuditEventType.TEMPLATE_VERSION_DEACTIVATED, Map.of());
		return version(actor, templateId, versionId);
	}

	// ---- helpers ---------------------------------------------------------------------------------------------------

	private void transition(SonrisaUserDetails actor, UUID templateId, UUID versionId, String to, AuditEventType type,
			Map<String, Object> extra) {
		tx.executeWithoutResult(status -> {
			repository.setStatus(versionId, to);
			Map<String, Object> details = new LinkedHashMap<>(extra);
			details.put("templateId", templateId);
			details.put("versionId", versionId);
			details.put("to", to);
			audit.record(type, AuditOutcome.SUCCESS, actor.id(), actor.username(), null, details);
		});
	}

	private ImportedTemplate importOrReject(SonrisaUserDetails actor, byte[] bytes, Map<String, List<String>> priorKeys) {
		if (bytes == null || bytes.length == 0) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Seleccione un archivo Word (.docx).");
		}
		try {
			return importer.importDocx(bytes, label -> manifest.match(label).map(FieldManifest.Entry::key), priorKeys);
		}
		catch (InvalidDocxException ex) {
			// Only the machine reason is audited: never the content or the name of anything inside the file.
			independentTx.executeWithoutResult(status -> audit.record(AuditEventType.TEMPLATE_UPLOAD_REJECTED,
					AuditOutcome.FAILURE, actor.id(), actor.username(), null, Map.of("reason", ex.reason().name())));
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, rejection(ex.reason()));
		}
	}

	private static String rejection(InvalidDocxException.Reason reason) {
		return switch (reason) {
			case NOT_A_DOCX, MISSING_DOCUMENT_PART, MALFORMED_XML -> "El archivo no es un documento Word (.docx) válido.";
			case MACROS_OR_EMBEDDED_OBJECTS -> "El documento contiene macros u objetos incrustados y no se acepta.";
			case TOO_LARGE, TOO_MANY_ENTRIES, ENTRY_TOO_LARGE, COMPRESSION_RATIO, TOO_MANY_BLOCKS ->
				"El documento excede los límites de tamaño o complejidad permitidos.";
			default -> "El documento no pudo procesarse de forma segura.";
		};
	}

	private StoredFile storeOriginal(SonrisaUserDetails actor, String originalName, byte[] bytes) {
		return files.store(actor, originalName == null || originalName.isBlank() ? "plantilla.docx" : originalName, null,
				FileCategory.CONSENT_TEMPLATE, new java.io.ByteArrayInputStream(bytes), MANAGE);
	}

	private void validateNew(NewTemplate meta) {
		if (meta == null || meta.code() == null || !CODE.matcher(meta.code()).matches()) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El código debe tener entre 2 y 60 caracteres: mayúsculas, números y guion bajo.");
		}
		if (meta.name() == null || meta.name().isBlank() || meta.name().length() > 150) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "El nombre es obligatorio y admite hasta 150 caracteres.");
		}
		if (meta.docClass() == null || !CLASSES.contains(meta.docClass())) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La clase de documento no es válida.");
		}
	}

	private List<FieldInput> validateFields(List<FieldInput> input) {
		if (input == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "La lista de campos es obligatoria.");
		}
		Set<String> keys = new TreeSet<>();
		List<FieldInput> result = new ArrayList<>();
		for (FieldInput f : input) {
			if (f == null || f.key() == null || !KEY.matcher(f.key()).matches()) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "La clave de un campo no es válida.");
			}
			if (!keys.add(f.key())) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "La clave de campo «" + f.key() + "» está repetida.");
			}
			if (f.label() == null || f.label().isBlank() || f.label().length() > 200) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "Cada campo necesita una etiqueta de hasta 200 caracteres.");
			}
			if (f.type() == null || !FIELD_TYPES.contains(f.type()) || f.source() == null || !SOURCES.contains(f.source())) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "El tipo u origen de un campo no es válido.");
			}
			boolean choice = f.type().equals("SINGLE_CHOICE") || f.type().equals("MULTI_CHOICE");
			if (choice && (f.options() == null || f.options().isEmpty() || f.options().size() > 40
					|| f.options().stream().anyMatch(o -> o == null || o.isBlank() || o.length() > 120))) {
				throw new ApiException(HttpStatus.BAD_REQUEST, "Los campos de selección necesitan entre 1 y 40 opciones.");
			}
			result.add(f);
		}
		return result;
	}

	private VersionRow versionOf(UUID templateId, UUID versionId) {
		return repository.findVersion(versionId).filter(v -> v.templateId().equals(templateId))
				.orElseThrow(TemplateService::templateNotFound);
	}

	private VersionRow requireStatus(UUID templateId, UUID versionId, String expected) {
		VersionRow version = versionOf(templateId, versionId);
		if (!expected.equals(version.status())) {
			throw new ApiException(HttpStatus.CONFLICT, "La versión debe estar en estado " + expected + " para esta acción.");
		}
		return version;
	}

	private StoredTemplateContent parse(String contentJson) {
		try {
			return json.readValue(contentJson, StoredTemplateContent.class);
		}
		catch (JacksonException ex) {
			throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "El contenido de la plantilla no pudo leerse.");
		}
	}

	private FieldView fieldView(FieldRow row) {
		List<String> options = null;
		if (row.optionsJson() != null) {
			options = json.readValue(row.optionsJson(), new tools.jackson.core.type.TypeReference<List<String>>() {
			});
		}
		return new FieldView(row.key(), row.label(), row.type(), row.required(), row.source(), options, row.anchor(), row.position());
	}

	static List<SuggestedSigner> suggestedSigners(DocumentContent content) {
		Map<SignerRole, int[]> counts = new java.util.EnumMap<>(SignerRole.class);
		Map<SignerRole, String> captions = new java.util.EnumMap<>(SignerRole.class);
		List<Block> all = new ArrayList<>(content.body());
		all.addAll(content.header());
		all.addAll(content.footer());
		collect(all, counts, captions);
		List<SuggestedSigner> result = new ArrayList<>();
		counts.forEach((role, n) -> result.add(new SuggestedSigner(role.name(), captions.get(role), n[0])));
		return result;
	}

	private static void collect(List<Block> blocks, Map<SignerRole, int[]> counts, Map<SignerRole, String> captions) {
		for (Block block : blocks) {
			if (block instanceof SignatureBlock s) {
				counts.computeIfAbsent(s.role(), r -> new int[1])[0]++;
				captions.putIfAbsent(s.role(), s.label());
			}
			else if (block instanceof TableBlock t) {
				for (List<Cell> row : t.rows()) {
					for (Cell cell : row) {
						collect(cell.blocks(), counts, captions);
					}
				}
			}
		}
	}

	private static String extensionOf(String contentType) {
		return "image/png".equals(contentType) ? ".png" : ".jpg";
	}

	private static String truncate(String text, int max) {
		return text == null || text.length() <= max ? text : text.substring(0, max);
	}

	private static com.sonrisa.documents.issuance.DocumentLinkPolicy.Rule linkRule(CatalogRow r) {
		return com.sonrisa.documents.issuance.DocumentLinkPolicy.ruleFor(r.code(), r.docClass());
	}

	private static CatalogEntry entry(CatalogRow r) {
		return new CatalogEntry(r.id(), r.code(), r.name(), r.docClass(), r.active(), r.currentVersionId(),
				r.currentVersionNo(), r.approvedAt() == null ? null : r.approvedAt().toInstant(), r.latestVersionId(),
				r.latestVersionNo(), r.latestStatus(), linkRule(r).scope().name(), linkRule(r).itemRequired());
	}

	private static VersionSummary summary(VersionRow v) {
		return new VersionSummary(v.id(), v.versionNo(), v.status(), v.originalSha256(), v.contentSha256(),
				v.uploadedAt().toInstant(), v.approvedAt() == null ? null : v.approvedAt().toInstant(), v.approvedByName(),
				v.validFrom(), v.validUntil());
	}

	private static ApiException templateNotFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "La plantilla o su versión no existe.");
	}

	private static boolean has(SonrisaUserDetails actor, String permission) {
		return actor != null && actor.permissions().contains(permission);
	}

	private static void requirePermission(SonrisaUserDetails actor, String permission) {
		if (!has(actor, permission)) {
			throw new AccessDeniedException("Missing permission " + permission);
		}
	}

	private static void requireAny(SonrisaUserDetails actor, String... permissions) {
		for (String p : permissions) {
			if (has(actor, p)) {
				return;
			}
		}
		throw new AccessDeniedException("Missing permission");
	}
}
