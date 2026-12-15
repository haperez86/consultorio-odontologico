package com.sonrisa.clinical.orthodontics.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.clinical.orthodontics.application.OrthodonticRules.ValueInput;
import com.sonrisa.clinical.orthodontics.domain.OrthodonticField;
import com.sonrisa.clinical.orthodontics.persistence.ClinicalValueRepository;
import com.sonrisa.clinical.orthodontics.persistence.ClinicalValueRepository.SnapshotRow;
import com.sonrisa.clinical.orthodontics.persistence.ClinicalValueRepository.VersionRow;
import com.sonrisa.shared.web.ApiException;

/**
 * What the documents module needs from the orthodontic values: whether a record can issue a consent, the freezing of the five
 * confirmed values with the document, and the digest of that snapshot for the approval fingerprint. The document never reads
 * the clinical record again once it is issued: it prints, and verifies, its own snapshot.
 */
@Service
public class OrthodonticDocumentValues {

	public static final String NOT_APPLICABLE_TEXT = "No aplica";

	public record Missing(String fieldKey, String label, String reason) {
	}

	public record Entry(String fieldKey, String label, int versionNo, String valueKind, String displayText,
			String printedJustification, String confirmedByName, Instant confirmedAt) {
	}

	public record Readiness(boolean ready, List<Missing> missing, List<Entry> values) {
	}

	private final ClinicalValueRepository repository;
	private final OrthodonticRules rules;
	private final AuditService audit;
	private final TransactionTemplate independent;

	OrthodonticDocumentValues(ClinicalValueRepository repository, OrthodonticRules rules, AuditService audit,
			PlatformTransactionManager transactionManager) {
		this.repository = repository;
		this.rules = rules;
		this.audit = audit;
		this.independent = new TransactionTemplate(transactionManager);
		this.independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
	}

	/** What is printed for a value: the value, the pieces, the scope, or "No aplica" plus ONLY the printed explanation. */
	public static String displayText(String kind, String valueText, List<Integer> teeth, String scopeCode, String printed) {
		return switch (kind) {
			case OrthodonticRules.KIND_NOT_APPLICABLE -> NOT_APPLICABLE_TEXT + ": " + printed;
			case OrthodonticRules.KIND_SCOPE -> scopeCode;
			default -> valueText != null ? valueText : OrthodonticValueService.teethText(teeth);
		};
	}

	private static Entry entry(VersionRow v) {
		OrthodonticField f = OrthodonticField.of(v.fieldKey()).orElseThrow();
		return new Entry(f.key(), f.label(), v.versionNo(), v.valueKind(),
				displayText(v.valueKind(), v.valueText(), v.teeth(), v.scopeCode(), v.printedJustification()),
				v.printedJustification(), v.confirmedByName(), v.confirmedAt() == null ? null : v.confirmedAt().toInstant());
	}

	private static Entry entry(SnapshotRow s) {
		OrthodonticField f = OrthodonticField.of(s.fieldKey()).orElseThrow();
		return new Entry(f.key(), f.label(), s.versionNo(), s.valueKind(),
				displayText(s.valueKind(), s.valueText(), s.teeth(), s.scopeCode(), s.printedJustification()),
				s.printedJustification(), s.confirmedByName(), s.confirmedAt().toInstant());
	}

	/** Whether every one of the five values is the latest version of its record AND confirmed (and still valid). */
	public Readiness readiness(UUID recordId) {
		Map<String, VersionRow> current = new LinkedHashMap<>();
		if (recordId != null) {
			repository.current(recordId).forEach(r -> current.put(r.fieldKey(), r));
		}
		List<Missing> missing = new ArrayList<>();
		List<Entry> entries = new ArrayList<>();
		for (OrthodonticField f : OrthodonticField.values()) {
			VersionRow v = current.get(f.key());
			if (v == null) {
				missing.add(new Missing(f.key(), f.label(), "EMPTY"));
			}
			else if (!v.confirmed()) {
				missing.add(new Missing(f.key(), f.label(), "ENTERED"));
			}
			else {
				try {
					rules.validate(f, new ValueInput(v.valueKind(), v.valueText(), v.teeth(), v.scopeCode(), v.justification(),
							v.printedJustification()));
					entries.add(entry(v));
				}
				catch (ApiException ex) {
					missing.add(new Missing(f.key(), f.label(), "INVALID"));
				}
			}
		}
		return new Readiness(missing.isEmpty(), missing, entries);
	}

	public static String blockedMessage(List<Missing> missing) {
		return "Faltan datos clínicos de ortodoncia por confirmar: "
				+ missing.stream().map(Missing::label).collect(Collectors.joining(", ")) + ".";
	}

	/** Audits the blocked issuing in its own transaction, so the record survives the rollback of the issuing. */
	public void auditBlocked(UUID documentId, UUID recordId, UUID actorId, String actorEmail, List<Missing> missing) {
		independent.executeWithoutResult(s -> audit.record(AuditEventType.DOCUMENT_CLINICAL_VALUES_BLOCKED, AuditOutcome.FAILURE,
				actorId, actorEmail, null, Map.of("documentId", documentId, "recordId", String.valueOf(recordId), "fieldKeys",
						missing.stream().map(Missing::fieldKey).toList())));
	}

	/**
	 * Freezes the five confirmed values of the record with the document, in the caller's transaction (the issuing's). The
	 * database refuses a copy that is not a faithful copy of a confirmed version, and refuses it once the document is issued.
	 */
	public List<Entry> freeze(UUID documentId, UUID recordId, UUID actorId, String actorEmail) {
		Readiness readiness = readiness(recordId);
		if (!readiness.ready()) {
			throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, blockedMessage(readiness.missing()));
		}
		for (VersionRow v : repository.current(recordId)) {
			repository.insertSnapshot(UUID.randomUUID(), documentId, v, snapshotSha256(v));
		}
		audit.record(AuditEventType.DOCUMENT_CLINICAL_SNAPSHOT_FROZEN, AuditOutcome.SUCCESS, actorId, actorEmail, null,
				Map.of("documentId", documentId, "recordId", recordId, "fieldKeys", OrthodonticField.keys()));
		return snapshotEntries(documentId);
	}

	public List<Entry> snapshotEntries(UUID documentId) {
		return repository.snapshot(documentId).stream().map(OrthodonticDocumentValues::entry).toList();
	}

	/** Text printed in each blank, straight from the snapshot of the document. */
	public Map<String, String> printedValues(UUID documentId) {
		Map<String, String> out = new LinkedHashMap<>();
		snapshotEntries(documentId).forEach(e -> out.put(e.fieldKey(), e.displayText()));
		return out;
	}

	/** Confirmed values of the record as the draft would print them (a preview; nothing is frozen). */
	public Map<String, String> draftValues(UUID recordId) {
		Map<String, String> out = new LinkedHashMap<>();
		readiness(recordId).values().forEach(e -> out.put(e.fieldKey(), e.displayText()));
		return out;
	}

	public Optional<Instant> frozenAt(UUID documentId) {
		return repository.snapshot(documentId).stream().map(s -> s.createdAt().toInstant()).max(Instant::compareTo);
	}

	// ---- hashes ----------------------------------------------------------------------------------------------------

	private static String part(Object o) {
		return o == null ? "\u0001" : o.toString();
	}

	/** Hash of what one frozen value contains, including its confirmation and the exact version copied. */
	static String snapshotSha256(VersionRow v) {
		return OrthodonticValueService.sha256(String.join("\u001f", v.fieldKey(), v.valueKind(), part(v.valueText()),
				part(v.teeth() == null ? null : OrthodonticValueService.teethText(v.teeth())), part(v.scopeCode()),
				part(v.justification()), part(v.printedJustification()), v.source(), v.id().toString(), v.confirmationId().toString(),
				v.confirmedContentSha256(), v.confirmedBy().toString(), v.confirmedAt().toInstant().toString()));
	}

	static String recomputed(SnapshotRow s) {
		return OrthodonticValueService.sha256(String.join("\u001f", s.fieldKey(), s.valueKind(), part(s.valueText()),
				part(s.teeth() == null ? null : OrthodonticValueService.teethText(s.teeth())), part(s.scopeCode()),
				part(s.justification()), part(s.printedJustification()), s.source(), s.sourceVersionId().toString(),
				s.confirmationId().toString(), s.confirmedContentSha256(), s.confirmedBy().toString(),
				s.confirmedAt().toInstant().toString()));
	}

	/**
	 * Digest of the snapshot of a document for the approval fingerprint (V22): the {@code snapshot_sha256} of every row, ordered
	 * by field key. A row whose content no longer matches its recorded hash is reported with both, so any alteration of the
	 * frozen values changes the digest. Empty when the document has no snapshot.
	 */
	public Optional<String> snapshotDigest(UUID documentId) {
		List<SnapshotRow> rows = repository.snapshot(documentId);
		if (rows.isEmpty()) {
			return Optional.empty();
		}
		String joined = rows.stream().map(r -> {
			String live = recomputed(r);
			return r.fieldKey() + ":" + (live.equals(r.snapshotSha256()) ? r.snapshotSha256() : "ALTERED:" + r.snapshotSha256() + "/" + live);
		}).collect(Collectors.joining("\n"));
		return Optional.of(OrthodonticValueService.sha256(joined));
	}
}
