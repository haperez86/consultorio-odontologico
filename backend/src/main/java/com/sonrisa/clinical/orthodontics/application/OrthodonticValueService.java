package com.sonrisa.clinical.orthodontics.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.clinical.application.ClinicalGateway;
import com.sonrisa.clinical.application.ClinicalGateway.RecordRef;
import com.sonrisa.clinical.orthodontics.application.OrthodonticRules.ValueInput;
import com.sonrisa.clinical.orthodontics.domain.OrthodonticField;
import com.sonrisa.clinical.orthodontics.domain.OrthodonticViews.Confirmation;
import com.sonrisa.clinical.orthodontics.domain.OrthodonticViews.FieldState;
import com.sonrisa.clinical.orthodontics.domain.OrthodonticViews.State;
import com.sonrisa.clinical.orthodontics.domain.OrthodonticViews.Suggestion;
import com.sonrisa.clinical.orthodontics.domain.OrthodonticViews.Version;
import com.sonrisa.clinical.orthodontics.persistence.ClinicalValueRepository;
import com.sonrisa.clinical.orthodontics.persistence.ClinicalValueRepository.PlanTooth;
import com.sonrisa.clinical.orthodontics.persistence.ClinicalValueRepository.VersionRow;
import com.sonrisa.documents.professional.ProfessionalLookup;
import com.sonrisa.documents.professional.ProfessionalProfileResolver;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Orthodontic clinical values of a record (DP-04): every value is an immutable version the dentist enters, and is confirmed
 * one by one by a verified professional. A suggestion is only calculated when reading and never becomes a value by itself.
 * Audit events carry ids, keys and versions, never clinical text. The clinical choices (lists, scopes, minimums) are
 * configuration pending clinical ratification.
 */
@Service
public class OrthodonticValueService {

	public static final String WRITE = "clinical:write";
	static final String NO_CHANGES = "No hay cambios respecto de la versión vigente.";
	static final String STALE = "El valor cambió mientras lo editabas. Recarga e inténtalo de nuevo.";

	/** Body of a save: always creates a new, unconfirmed version. */
	public record SaveCommand(Integer expectedVersionNo, String valueKind, String valueText, List<Integer> teeth, String scopeCode,
			String justification, String printedJustification, String action, UUID sourceRefId) {
	}

	private static final Set<String> ACTIONS = Set.of("TYPED", "SUGGESTION_COPIED", "SUGGESTION_EDITED");

	private final ClinicalValueRepository values;
	private final ClinicalGateway gateway;
	private final OrthodonticRules rules;
	private final OrthodonticSettings settings;
	private final ProfessionalProfileResolver professionals;

	OrthodonticValueService(ClinicalValueRepository values, ClinicalGateway gateway, OrthodonticRules rules,
			OrthodonticSettings settings, ProfessionalProfileResolver professionals) {
		this.values = values;
		this.gateway = gateway;
		this.rules = rules;
		this.settings = settings;
		this.professionals = professionals;
	}

	// ---- reading ---------------------------------------------------------------------------------------------------

	@Transactional(readOnly = true)
	public State state(SonrisaUserDetails actor, UUID patientId) {
		RecordRef ref = gateway.requireRecord(patientId);
		return buildState(actor, ref.id());
	}

	@Transactional(readOnly = true)
	public List<Version> history(UUID patientId, String fieldKey) {
		RecordRef ref = gateway.requireRecord(patientId);
		OrthodonticField field = field(fieldKey);
		return values.history(ref.id(), field.key()).stream().map(OrthodonticValueService::view).toList();
	}

	private State buildState(SonrisaUserDetails actor, UUID recordId) {
		Map<String, VersionRow> current = new LinkedHashMap<>();
		values.current(recordId).forEach(r -> current.put(r.fieldKey(), r));
		List<PlanTooth> plan = values.planTeeth(recordId);
		List<String> diagnoses = values.activeDiagnoses(recordId);
		List<FieldState> fields = new ArrayList<>();
		for (OrthodonticField f : OrthodonticField.values()) {
			VersionRow row = current.get(f.key());
			String status = row == null ? "EMPTY" : row.confirmed() ? "CONFIRMED" : "ENTERED";
			List<Suggestion> suggestions = f != OrthodonticField.INVOLVED_TEETH ? List.of() : plan.stream()
					.map(p -> new Suggestion("TREATMENT_PLAN", "Ítem " + p.seq() + " del plan «" + p.planTitle() + "»", null,
							List.of(p.toothCode()), p.itemId()))
					.toList();
			List<String> references = f == OrthodonticField.ORTHODONTIC_DIAGNOSIS ? diagnoses : List.of();
			fields.add(new FieldState(f.key(), f.label(), true, f.allowsNotApplicable(), f.allowsScope(), status,
					row == null ? null : view(row), suggestions, references));
		}
		boolean canWrite = actor.permissions().contains(WRITE);
		boolean canConfirm = canWrite && professionals.lookup(actor.id()).isVerified();
		List<String> pending = fields.stream().filter(f -> !"CONFIRMED".equals(f.status())).map(FieldState::fieldKey).toList();
		return new State(recordId, canWrite, canConfirm, settings.view(), fields, fields.size() - pending.size(), pending);
	}

	static Version view(VersionRow r) {
		return new Version(r.id(), r.versionNo(), r.valueKind(), r.valueText(), r.teeth(), r.scopeCode(), r.justification(),
				r.printedJustification(), r.source(), r.action(), r.enteredByName(), r.enteredAt().toInstant(),
				r.confirmed() ? new Confirmation(r.confirmedByName(), r.confirmedAt().toInstant()) : null);
	}

	private static OrthodonticField field(String key) {
		return OrthodonticField.of(key).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El dato clínico no existe."));
	}

	private FieldState fieldState(SonrisaUserDetails actor, UUID recordId, OrthodonticField field) {
		return buildState(actor, recordId).fields().stream().filter(f -> f.fieldKey().equals(field.key())).findFirst().orElseThrow();
	}

	// ---- entering a value ------------------------------------------------------------------------------------------

	/** Always creates a new version WITHOUT confirmation: editing never keeps or moves a previous confirmation. */
	@Transactional
	public FieldState save(SonrisaUserDetails actor, UUID patientId, String fieldKey, SaveCommand cmd) {
		RecordRef ref = gateway.requireWritableRecord(patientId);
		OrthodonticField field = field(fieldKey);
		VersionRow latest = values.latest(ref.id(), field.key()).orElse(null);
		int latestNo = latest == null ? 0 : latest.versionNo();
		if (cmd.expectedVersionNo() == null || cmd.expectedVersionNo() != latestNo) {
			throw new ApiException(HttpStatus.CONFLICT, STALE);
		}
		String action = cmd.action() == null ? "TYPED" : cmd.action();
		if (!ACTIONS.contains(action)) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "La acción indicada no es válida.");
		}
		ValueInput input = new ValueInput(cmd.valueKind(), cmd.valueText(), cmd.teeth(), cmd.scopeCode(), cmd.justification(),
				cmd.printedJustification());
		rules.validate(field, input);
		String source = "DENTIST_ENTRY";
		String refType = null;
		UUID refId = null;
		if ("TYPED".equals(action)) {
			if (cmd.sourceRefId() != null) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Un valor escrito por el odontólogo no tiene sugerencia de origen.");
			}
		}
		else {
			if (field != OrthodonticField.INVOLVED_TEETH || cmd.sourceRefId() == null) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Solo los dientes comprometidos tienen sugerencias del plan de tratamiento.");
			}
			PlanTooth origin = values.planTooth(ref.id(), cmd.sourceRefId())
					.orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "La sugerencia ya no existe en el plan de tratamiento."));
			if ("SUGGESTION_COPIED".equals(action) && !(OrthodonticRules.KIND_VALUE.equals(cmd.valueKind())
					&& List.of(origin.toothCode()).equals(cmd.teeth()))) {
				throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "El valor copiado no coincide con la sugerencia.");
			}
			source = "TREATMENT_PLAN";
			refType = "TREATMENT_ITEM";
			refId = origin.itemId();
		}
		if (latest != null && same(latest, input)) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, NO_CHANGES);
		}
		UUID id = UUID.randomUUID();
		try {
			values.insertVersion(id, ref.id(), field.key(), latestNo + 1, input.valueKind(), input.valueText(), input.teeth(),
					input.scopeCode(), input.justification(), input.printedJustification(), source, refType, refId, action,
					latest == null ? null : latest.id(), actor.id());
		}
		catch (DuplicateKeyException ex) { // two edits of the same version: only one wins
			throw new ApiException(HttpStatus.CONFLICT, STALE);
		}
		Map<String, String> details = audit(ref.id(), field, latestNo + 1);
		details.put("valueKind", input.valueKind());
		details.put("action", action);
		gateway.audit(AuditEventType.CLINICAL_VALUE_ENTERED, actor, patientId, details);
		if (!"TYPED".equals(action)) {
			gateway.audit(AuditEventType.CLINICAL_VALUE_SUGGESTION_USED, actor, patientId, audit(ref.id(), field, latestNo + 1));
		}
		return fieldState(actor, ref.id(), field);
	}

	private static boolean same(VersionRow v, ValueInput in) {
		List<Integer> a = v.teeth() == null ? List.of() : v.teeth();
		List<Integer> b = in.teeth() == null ? List.of() : in.teeth();
		return v.valueKind().equals(in.valueKind()) && java.util.Objects.equals(v.valueText(), in.valueText()) && a.equals(b)
				&& java.util.Objects.equals(v.scopeCode(), in.scopeCode())
				&& java.util.Objects.equals(v.justification(), in.justification())
				&& java.util.Objects.equals(v.printedJustification(), in.printedJustification());
	}

	private static Map<String, String> audit(UUID recordId, OrthodonticField field, int versionNo) {
		Map<String, String> details = new LinkedHashMap<>();
		details.put("recordId", recordId.toString());
		details.put("fieldKey", field.key());
		details.put("versionNo", String.valueOf(versionNo));
		return details;
	}

	// ---- confirming ------------------------------------------------------------------------------------------------

	/** One value at a time. Needs clinical:write (checked at the route) and a current professional link of the user (V16). */
	@Transactional
	public FieldState confirm(SonrisaUserDetails actor, UUID patientId, String fieldKey, Integer versionNo) {
		ProfessionalLookup lookup = professionals.lookup(actor.id());
		if (!lookup.isVerified()) {
			throw new ApiException(HttpStatus.FORBIDDEN, "Para confirmar datos clínicos su usuario debe tener un perfil profesional verificado. "
					+ lookup.userMessage());
		}
		RecordRef ref = gateway.requireWritableRecord(patientId);
		OrthodonticField field = field(fieldKey);
		VersionRow latest = values.latest(ref.id(), field.key())
				.orElseThrow(() -> new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Aún no hay un valor para confirmar."));
		if (versionNo == null || versionNo != latest.versionNo()) {
			throw new ApiException(HttpStatus.CONFLICT, STALE);
		}
		if (latest.confirmed()) {
			throw new ApiException(HttpStatus.CONFLICT, "Esta versión ya está confirmada.");
		}
		// V3: what is confirmed must still be a valid, non-empty value under the current rules
		rules.validate(field, new ValueInput(latest.valueKind(), latest.valueText(), latest.teeth(), latest.scopeCode(),
				latest.justification(), latest.printedJustification()));
		try {
			values.insertConfirmation(UUID.randomUUID(), latest, actor.id(),
					contentSha256(latest.valueKind(), latest.justification(), latest.printedJustification()));
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, "Esta versión ya está confirmada.");
		}
		gateway.audit(AuditEventType.CLINICAL_VALUE_CONFIRMED, actor, patientId, audit(ref.id(), field, latest.versionNo()));
		return fieldState(actor, ref.id(), field);
	}

	// ---- hashes (shared with the document snapshot) -----------------------------------------------------------------

	static String sha256(String text) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** Same formula as the database function {@code orthodontic_content_sha256}: kind, full and printed text. */
	static String contentSha256(String kind, String justification, String printed) {
		return sha256(kind + "\u001f" + (justification == null ? "" : justification) + "\u001f" + (printed == null ? "" : printed));
	}

	static String teethText(List<Integer> teeth) {
		return teeth == null ? "" : teeth.stream().map(String::valueOf).collect(Collectors.joining(", "));
	}
}
