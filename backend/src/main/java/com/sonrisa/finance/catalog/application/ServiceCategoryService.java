package com.sonrisa.finance.catalog.application;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.finance.catalog.persistence.ServiceCategoryRepository;
import com.sonrisa.finance.shared.FinanceAudit;
import com.sonrisa.finance.shared.FinanceException;
import com.sonrisa.finance.shared.FinanceText;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Administrable service categories (RF-083). None is seeded: the clinic decides its categories. Authorization
 * ({@code finance:config:manage}) is enforced by the controller and repeated here.
 */
@Service
public class ServiceCategoryService {

	public record CategoryView(UUID id, String code, String label, boolean active, Instant createdAt) {
	}

	private static final Pattern CODE = Pattern.compile("^[A-Z0-9_]{2,40}$");
	private static final String DUPLICATE = "Ya existe una categoría con ese código o nombre.";

	private final ServiceCategoryRepository repository;
	private final FinanceAudit audit;

	ServiceCategoryService(ServiceCategoryRepository repository, FinanceAudit audit) {
		this.repository = repository;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public List<CategoryView> list() {
		return repository.findAll();
	}

	@Transactional
	public CategoryView create(SonrisaUserDetails actor, String code, String label) {
		requireManage(actor);
		String cleanCode = code == null ? "" : code.strip().toUpperCase();
		if (!CODE.matcher(cleanCode).matches()) {
			throw FinanceException.invalid("El código debe tener de 2 a 40 caracteres: letras mayúsculas, dígitos o guion bajo.");
		}
		String cleanLabel = FinanceText.required(label, 80, "El nombre de la categoría");
		if (repository.codeExists(cleanCode) || repository.labelExists(cleanLabel, null)) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		UUID id = UUID.randomUUID();
		try {
			repository.insert(id, cleanCode, cleanLabel, actor.id());
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		audit(actor, id, "created", cleanCode);
		return repository.find(id).orElseThrow();
	}

	@Transactional
	public CategoryView update(SonrisaUserDetails actor, UUID id, String label, Boolean active) {
		requireManage(actor);
		CategoryView before = find(id);
		String cleanLabel = FinanceText.required(label, 80, "El nombre de la categoría");
		if (repository.labelExists(cleanLabel, id)) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		boolean newActive = active == null ? before.active() : active;
		try {
			repository.update(id, cleanLabel, newActive);
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		audit(actor, id, "updated", before.code());
		return find(id);
	}

	/** The category of a code (404 when unknown, 409 when inactive): used by the catalog to classify a service. */
	@Transactional(readOnly = true)
	public CategoryView requireActiveByCode(String code) {
		CategoryView category = repository.findByCode(code == null ? "" : code.strip().toUpperCase())
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La categoría de servicio no existe."));
		if (!category.active()) {
			throw new ApiException(HttpStatus.CONFLICT, "La categoría de servicio está inactiva.");
		}
		return category;
	}

	private CategoryView find(UUID id) {
		return repository.find(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La categoría de servicio no existe."));
	}

	private void audit(SonrisaUserDetails actor, UUID id, String action, String code) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("area", "service_category");
		details.put("action", action);
		details.put("categoryId", id.toString());
		details.put("code", code);
		audit.success(AuditEventType.FINANCE_CONFIG_CHANGED, actor, details);
	}

	private static void requireManage(SonrisaUserDetails actor) {
		if (!actor.permissions().contains("finance:config:manage")) {
			throw new org.springframework.security.access.AccessDeniedException("finance:config:manage");
		}
	}
}
