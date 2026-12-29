package com.sonrisa.catalog.application;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.application.AuditService;
import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.audit.domain.AuditOutcome;
import com.sonrisa.catalog.domain.ServiceEntry;
import com.sonrisa.catalog.persistence.ServiceRepository;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Service catalog (RF-005). Services are never deleted, only deactivated. Every change is audited in the same
 * transaction with ids and field names only. Other modules use {@link #summaries} and {@link #requireActive}.
 */
@Service
public class CatalogService {

	private static final String DUPLICATE_NAME = "Ya existe un servicio con ese nombre.";

	private final ServiceRepository repository;
	private final AuditService audit;
	private final TariffService tariffs;

	CatalogService(ServiceRepository repository, AuditService audit, TariffService tariffs) {
		this.repository = repository;
		this.audit = audit;
		this.tariffs = tariffs;
	}

	@Transactional(readOnly = true)
	public List<ServiceEntry> list(Boolean active) {
		return repository.findAll(active);
	}

	@Transactional(readOnly = true)
	public ServiceEntry get(UUID id) {
		return find(id);
	}

	@Transactional
	public ServiceEntry create(SonrisaUserDetails actor, ServiceEntry requested) {
		String key = nameKey(requested.name());
		if (repository.nameKeyExists(key, null)) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_NAME);
		}
		ServiceEntry created = withId(requested, UUID.randomUUID());
		try {
			repository.insert(created, key);
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_NAME);
		}
		auditChange(actor, created.id(), "created", null);
		return find(created.id());
	}

	@Transactional
	public ServiceEntry update(SonrisaUserDetails actor, UUID id, ServiceEntry requested) {
		ServiceEntry before = find(id);
		String key = nameKey(requested.name());
		if (repository.nameKeyExists(key, id)) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_NAME);
		}
		try {
			repository.update(withId(requested, id), key);
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE_NAME);
		}
		List<String> changed = new ArrayList<>();
		compare(changed, "name", before.name(), requested.name());
		compare(changed, "description", before.description(), requested.description());
		compare(changed, "category", before.category(), requested.category());
		compare(changed, "suggestedDurationMinutes", before.suggestedDurationMinutes(),
				requested.suggestedDurationMinutes());
		compare(changed, "priceType", before.priceType(), requested.priceType());
		boolean priceChanged = !Objects.equals(
				before.referencePrice() == null ? null : before.referencePrice().stripTrailingZeros(),
				requested.referencePrice() == null ? null : requested.referencePrice().stripTrailingZeros());
		if (priceChanged) {
			changed.add("referencePrice");
		}
		// The tariff history is never skipped (RF-086): a changed price leaves a validated row with the actor.
		if (requested.referencePrice() != null && (priceChanged || !Objects.equals(before.priceType(), requested.priceType()))) {
			tariffs.recordDirectUpdate(actor, id, requested.priceType(), requested.referencePrice());
		}
		if (!changed.isEmpty()) {
			auditChange(actor, id, "updated", changed);
		}
		return find(id);
	}

	@Transactional
	public ServiceEntry setActive(SonrisaUserDetails actor, UUID id, boolean active) {
		ServiceEntry before = find(id);
		if (before.active() != active) {
			repository.setActive(id, active);
			auditChange(actor, id, active ? "activated" : "deactivated", null);
		}
		return find(id);
	}

	/** Names and durations by id (unknown ids are absent from the map). */
	@Transactional(readOnly = true)
	public Map<UUID, ServiceSummary> summaries(Collection<UUID> ids) {
		return repository.findByIds(ids).stream().map(CatalogService::summary)
				.collect(Collectors.toMap(ServiceSummary::id, Function.identity()));
	}

	/** The service, 404 if it does not exist or 409 if it is inactive. */
	@Transactional(readOnly = true)
	public ServiceSummary requireActive(UUID id) {
		ServiceEntry service = find(id);
		if (!service.active()) {
			throw new ApiException(HttpStatus.CONFLICT, "El servicio está inactivo.");
		}
		return summary(service);
	}

	private ServiceEntry find(UUID id) {
		return repository.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El servicio no existe."));
	}

	private static ServiceSummary summary(ServiceEntry s) {
		return new ServiceSummary(s.id(), s.name(), s.suggestedDurationMinutes(), s.active());
	}

	private static ServiceEntry withId(ServiceEntry s, UUID id) {
		return new ServiceEntry(id, s.name(), s.description(), s.category(), s.suggestedDurationMinutes(),
				s.priceType(), s.referencePrice(), s.active(), s.createdAt(), s.updatedAt());
	}

	/** Lower-cased name with collapsed whitespace: the uniqueness key. */
	static String nameKey(String name) {
		return name.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
	}

	private void auditChange(SonrisaUserDetails actor, UUID serviceId, String action, List<String> changed) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("area", "service");
		details.put("action", action);
		details.put("serviceId", serviceId.toString());
		if (changed != null) {
			details.put("changedFields", changed);
		}
		audit.record(AuditEventType.SERVICE_CHANGED, AuditOutcome.SUCCESS, actor.id(), actor.username(), null, details);
	}

	private static void compare(List<String> changed, String field, Object before, Object after) {
		if (!Objects.equals(before, after)) {
			changed.add(field);
		}
	}
}
