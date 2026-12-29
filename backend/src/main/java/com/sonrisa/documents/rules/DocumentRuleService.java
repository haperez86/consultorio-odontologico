package com.sonrisa.documents.rules;

import java.time.LocalDate;
import java.time.Period;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.clinical.application.ClinicalGateway;
import com.sonrisa.documents.rules.DocumentRuleRepository.ResolvedRule;
import com.sonrisa.documents.rules.DocumentRuleRepository.RuleRow;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Service/template matrix (RF-057) and patient-profile rules (RF-058), plus the resolution of the document set a
 * treatment needs. The matrix is a proposal the dentist edits; nothing here invents which formats a service needs.
 */
@Service
public class DocumentRuleService {

	public static final String MANAGE = "template:manage";
	public static final String ISSUE = "document:issue";

	private static final Set<String> LEVELS = Set.of("REQUIRED", "RECOMMENDED", "OPTIONAL");
	private static final Set<String> CONDITIONS = Set.of("ANY", "MINOR", "SYSTEMIC_CONDITION");
	private static final List<String> LEVEL_ORDER = List.of("REQUIRED", "RECOMMENDED", "OPTIONAL");

	public record RuleInput(UUID serviceId, UUID templateId, String level, String condition) {
	}

	public record RuleView(UUID id, UUID serviceId, String serviceName, UUID templateId, String templateCode,
			String templateName, String level, String condition, boolean active, boolean templateActive,
			boolean templateHasCurrentVersion) {
	}

	/** Why a template is part of the set: which rule, for which service and under which patient condition. */
	public record Reason(UUID ruleId, UUID serviceId, String level, String condition) {
	}

	public record SetItem(UUID templateId, String code, String name, String docClass, String level, UUID currentVersionId,
			Integer currentVersionNo, boolean issuable, String blockedReason, boolean needsConfirmation, List<Reason> reasons,
			String linkScope, boolean itemRequired) {
	}

	public record DocumentSet(UUID patientId, List<UUID> serviceIds, boolean minor, String systemicCondition,
			List<SetItem> items) {
	}

	private final DocumentRuleRepository repository;
	private final AuditService audit;
	private final TransactionTemplate tx;
	private final int minorAgeYears;
	private final ClinicalGateway clinical;

	private final com.sonrisa.clinic.application.ClinicService clinic;

	DocumentRuleService(DocumentRuleRepository repository, AuditService audit, PlatformTransactionManager transactionManager,
			ClinicalGateway clinical, com.sonrisa.clinic.application.ClinicService clinic,
			@Value("${sonrisa.documents.minor-age-years:18}") int minorAgeYears) {
		this.clinic = clinic;
		this.repository = repository;
		this.clinical = clinical;
		this.audit = audit;
		this.tx = new TransactionTemplate(transactionManager);
		this.minorAgeYears = minorAgeYears;
	}

	// ---- matrix ----------------------------------------------------------------------------------------------------

	public List<RuleView> list(SonrisaUserDetails actor, UUID serviceId, boolean onlyActive) {
		requireAny(actor, MANAGE, ISSUE);
		return repository.list(serviceId, onlyActive).stream().map(DocumentRuleService::view).toList();
	}

	public RuleView create(SonrisaUserDetails actor, RuleInput input) {
		requirePermission(actor, MANAGE);
		String level = valid(input.level(), LEVELS, "El nivel debe ser REQUIRED, RECOMMENDED u OPTIONAL.");
		String condition = input.condition() == null ? "ANY" : valid(input.condition(), CONDITIONS,
				"La condición debe ser ANY, MINOR o SYSTEMIC_CONDITION.");
		if (input.templateId() == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Falta la plantilla.");
		}
		var template = repository.template(input.templateId())
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La plantilla no existe."));
		if (!template.active()) {
			throw new ApiException(HttpStatus.CONFLICT, "La plantilla está desactivada; actívela antes de asociarla.");
		}
		if (input.serviceId() != null) {
			var service = repository.service(input.serviceId())
					.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El servicio no existe."));
			if (!service.active()) {
				throw new ApiException(HttpStatus.CONFLICT, "El servicio está inactivo.");
			}
		}
		requireOwnService(template.docClass(), input.templateId(), input.serviceId());
		UUID id = UUID.randomUUID();
		try {
			tx.executeWithoutResult(status -> {
				repository.insert(id, input.serviceId(), input.templateId(), level, condition, actor.id());
				audit.record(AuditEventType.DOCUMENT_RULE_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
						details("CREATED", id, input.serviceId(), input.templateId(), level, condition));
			});
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT,
					"Ya existe una regla para esa plantilla, ese servicio y esa condición; edítela o reactívela.");
		}
		return get(id);
	}

	/** Only the level can change; a different service or condition is a different rule (deactivate and create). */
	public RuleView updateLevel(SonrisaUserDetails actor, UUID id, String newLevel) {
		requirePermission(actor, MANAGE);
		String level = valid(newLevel, LEVELS, "El nivel debe ser REQUIRED, RECOMMENDED u OPTIONAL.");
		RuleRow rule = find(id);
		tx.executeWithoutResult(status -> {
			repository.updateLevel(id, level);
			audit.record(AuditEventType.DOCUMENT_RULE_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
					details("LEVEL_CHANGED", id, rule.serviceId(), rule.templateId(), level, rule.condition()));
		});
		return get(id);
	}

	public RuleView setActive(SonrisaUserDetails actor, UUID id, boolean active) {
		requirePermission(actor, MANAGE);
		RuleRow rule = find(id);
		if (active && !rule.templateActive()) {
			throw new ApiException(HttpStatus.CONFLICT, "La plantilla está desactivada; no se puede reactivar la regla.");
		}
		if (active && !rule.active()) {
			requireOwnService(repository.template(rule.templateId()).orElseThrow().docClass(), rule.templateId(),
					rule.serviceId());
		}
		if (rule.active() != active) {
			tx.executeWithoutResult(status -> {
				repository.setActive(id, active);
				audit.record(AuditEventType.DOCUMENT_RULE_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null,
						details(active ? "ACTIVATED" : "DEACTIVATED", id, rule.serviceId(), rule.templateId(), rule.level(),
								rule.condition()));
			});
		}
		return get(id);
	}

	// ---- document set ----------------------------------------------------------------------------------------------

	/**
	 * Documents a treatment needs for a patient: the union of the active rules of every selected service (and the
	 * rules that apply to any service) whose patient condition holds, one entry per template with the strongest level.
	 * A systemic-condition rule is flagged for confirmation when no anamnesis was ever recorded; the clinical data
	 * itself never leaves the clinical record, only the resulting yes/no.
	 */
	public DocumentSet resolve(SonrisaUserDetails actor, UUID patientId, Collection<UUID> serviceIdInput) {
		requirePermission(actor, ISSUE);
		Set<UUID> serviceIds = new LinkedHashSet<>(serviceIdInput == null ? List.of() : serviceIdInput);
		if (serviceIds.isEmpty() || serviceIds.size() > 20) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Indique entre 1 y 20 servicios.");
		}
		if (repository.existingServices(serviceIds).size() != serviceIds.size()) {
			throw new ApiException(HttpStatus.NOT_FOUND, "Algún servicio no existe.");
		}
		LocalDate birth = repository.birthDate(patientId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El paciente no existe."));
		boolean minor = Period.between(birth, clinic.today()).getYears() < minorAgeYears;
		var systemic = repository.hasSystemicCondition(patientId);
		String systemicState = systemic.map(v -> v ? "YES" : "NO").orElse("UNKNOWN");

		Map<UUID, List<ResolvedRule>> byTemplate = new LinkedHashMap<>();
		for (ResolvedRule rule : repository.activeRulesFor(serviceIds)) {
			if (applies(rule, minor, systemicState)) {
				byTemplate.computeIfAbsent(rule.templateId(), k -> new ArrayList<>()).add(rule);
			}
		}
		List<SetItem> items = new ArrayList<>();
		for (List<ResolvedRule> rules : byTemplate.values()) {
			ResolvedRule first = rules.get(0);
			String level = rules.stream().map(ResolvedRule::level).min((a, b) -> LEVEL_ORDER.indexOf(a) - LEVEL_ORDER.indexOf(b))
					.orElse(first.level());
			boolean unconfirmed = "UNKNOWN".equals(systemicState) && rules.stream().allMatch(r -> "SYSTEMIC_CONDITION".equals(r.condition()));
			LocalDate today = clinic.today();
			String blocked = first.currentVersionId() == null ? "La plantilla no tiene una versión vigente aprobada."
					: first.validFrom() != null && today.isBefore(first.validFrom()) ? "La versión vigente aún no entra en vigencia."
					: first.validUntil() != null && today.isAfter(first.validUntil()) ? "La vigencia de la versión terminó."
					: null;
			boolean issuable = blocked == null;
			var linkRule = com.sonrisa.documents.issuance.DocumentLinkPolicy.ruleFor(first.templateCode(), first.docClass());
			items.add(new SetItem(first.templateId(), first.templateCode(), first.templateName(), first.docClass(), level,
					first.currentVersionId(), first.currentVersionNo(), issuable,
					blocked, unconfirmed,
					rules.stream().map(r -> new Reason(r.ruleId(), r.serviceId(), r.level(), r.condition())).toList(),
					linkRule.scope().name(), linkRule.itemRequired()));
		}
		items.sort((a, b) -> {
			int byLevel = LEVEL_ORDER.indexOf(a.level()) - LEVEL_ORDER.indexOf(b.level());
			return byLevel != 0 ? byLevel : a.code().compareTo(b.code());
		});
		return new DocumentSet(patientId, List.copyOf(serviceIds), minor, systemicState, items);
	}

	public record ServiceConsent(UUID serviceId, String serviceName, String state, List<String> missing) {
	}

	public record ConsentStatus(List<ServiceConsent> services, boolean unlinkedProcedures) {
	}

	/**
	 * Consent of the services attended in an encounter. Informative only: nothing is blocked by it. A service is listed as
	 * PENDING or SIGNED when a procedure consent is required for this patient, or NO_FORMAT when none is configured.
	 */
	@Transactional(readOnly = true)
	public ConsentStatus consentStatus(UUID patientId, UUID encounterId) {
		var record = clinical.requireRecord(patientId);
		clinical.requireEncounter(record.id(), encounterId);
		List<DocumentRuleRepository.EncounterService> attended = repository.encounterServices(encounterId);
		List<ServiceConsent> services = new ArrayList<>();
		if (!attended.isEmpty()) {
			LocalDate birth = repository.birthDate(patientId).orElseThrow();
			boolean minor = Period.between(birth, clinic.today()).getYears() < minorAgeYears;
			String systemicState = repository.hasSystemicCondition(patientId).map(v -> v ? "YES" : "NO").orElse("UNKNOWN");
			List<ResolvedRule> consents = repository.activeRulesFor(attended.stream().map(s -> s.id()).toList()).stream()
					.filter(r -> "PROCEDURE_CONSENT".equals(r.docClass())).toList();
			Set<UUID> signed = repository.signedTemplates(patientId);
			for (var service : attended) {
				List<ResolvedRule> own = consents.stream().filter(r -> service.id().equals(r.serviceId())).toList();
				if (own.isEmpty()) {
					services.add(new ServiceConsent(service.id(), service.name(), "NO_FORMAT", List.of()));
					continue;
				}
				List<ResolvedRule> required = own.stream()
						.filter(r -> "REQUIRED".equals(r.level()) && applies(r, minor, systemicState)).toList();
				if (!required.isEmpty()) {
					List<String> missing = required.stream().filter(r -> !signed.contains(r.templateId()))
							.map(ResolvedRule::templateName).distinct().toList();
					services.add(new ServiceConsent(service.id(), service.name(), missing.isEmpty() ? "SIGNED" : "PENDING",
							missing));
				}
			}
		}
		return new ConsentStatus(services, repository.hasProcedureWithoutService(encounterId));
	}

	private static boolean applies(ResolvedRule rule, boolean minor, String systemicState) {
		return switch (rule.condition()) {
			case "MINOR" -> minor;
			case "SYSTEMIC_CONDITION" -> !"NO".equals(systemicState);
			default -> true;
		};
	}

	/** A procedure consent is used only for its own service (owner decision of 2026-12-28). */
	private void requireOwnService(String docClass, UUID templateId, UUID serviceId) {
		if (!"PROCEDURE_CONSENT".equals(docClass)) {
			return;
		}
		if (serviceId == null) {
			throw new ApiException(HttpStatus.BAD_REQUEST, "Un consentimiento de procedimiento debe asociarse a un servicio.");
		}
		if (repository.tiedToAnotherService(templateId, serviceId)) {
			throw new ApiException(HttpStatus.CONFLICT, "Este consentimiento ya está asociado a otro servicio.");
		}
	}

	// ---- helpers ---------------------------------------------------------------------------------------------------

	private RuleView get(UUID id) {
		return view(find(id));
	}

	private RuleRow find(UUID id) {
		return repository.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La regla no existe."));
	}

	private static RuleView view(RuleRow r) {
		return new RuleView(r.id(), r.serviceId(), r.serviceName(), r.templateId(), r.templateCode(), r.templateName(),
				r.level(), r.condition(), r.active(), r.templateActive(), r.hasCurrentVersion());
	}

	private static Map<String, Object> details(String change, UUID ruleId, UUID serviceId, UUID templateId, String level,
			String condition) {
		Map<String, Object> d = new LinkedHashMap<>();
		d.put("change", change);
		d.put("ruleId", ruleId);
		d.put("serviceId", serviceId);
		d.put("templateId", templateId);
		d.put("level", level);
		d.put("condition", condition);
		return d;
	}

	private static String valid(String value, Set<String> allowed, String message) {
		if (value == null || !allowed.contains(value)) {
			throw new ApiException(HttpStatus.BAD_REQUEST, message);
		}
		return value;
	}

	private static boolean has(SonrisaUserDetails actor, String permission) {
		return actor.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(permission));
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
