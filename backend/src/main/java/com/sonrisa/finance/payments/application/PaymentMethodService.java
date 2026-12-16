package com.sonrisa.finance.payments.application;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.finance.payments.domain.PaymentViews.MethodView;
import com.sonrisa.finance.payments.persistence.PaymentRepository;
import com.sonrisa.finance.payments.persistence.PaymentRepository.MethodRow;
import com.sonrisa.finance.shared.FinanceAudit;
import com.sonrisa.finance.shared.FinanceException;
import com.sonrisa.finance.shared.FinanceText;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Administrable payment methods (P-25). None is seeded: the clinic decides them, and until it does no payment can be registered.
 * Reading needs {@code finance:read}; creating or editing needs {@code finance:config:manage} (enforced by the controller and here).
 */
@Service
public class PaymentMethodService {

	private static final Pattern CODE = Pattern.compile("^[A-Z0-9_]{2,40}$");
	private static final String DUPLICATE = "Ya existe un medio de pago con ese código o nombre.";

	private final PaymentRepository repository;
	private final FinanceAudit audit;

	PaymentMethodService(PaymentRepository repository, FinanceAudit audit) {
		this.repository = repository;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public List<MethodView> list() {
		return repository.methods().stream().map(PaymentMethodService::view).toList();
	}

	@Transactional
	public MethodView create(SonrisaUserDetails actor, String code, String label, Boolean requiresReference) {
		requireManage(actor);
		String cleanCode = code == null ? "" : code.strip().toUpperCase();
		if (!CODE.matcher(cleanCode).matches()) {
			throw FinanceException.invalid("El código debe tener de 2 a 40 caracteres: letras mayúsculas, dígitos o guion bajo.");
		}
		String cleanLabel = FinanceText.required(label, 80, "El nombre del medio de pago");
		if (repository.methodCodeExists(cleanCode) || repository.methodLabelExists(cleanLabel, null)) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		UUID id = UUID.randomUUID();
		try {
			repository.insertMethod(id, cleanCode, cleanLabel, Boolean.TRUE.equals(requiresReference), actor.id());
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		audit(actor, id, "created", cleanCode);
		return view(find(id));
	}

	@Transactional
	public MethodView update(SonrisaUserDetails actor, UUID id, String label, Boolean requiresReference, Boolean active) {
		requireManage(actor);
		MethodRow before = find(id);
		String cleanLabel = FinanceText.required(label, 80, "El nombre del medio de pago");
		if (repository.methodLabelExists(cleanLabel, id)) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		try {
			repository.updateMethod(id, cleanLabel, requiresReference == null ? before.requiresReference() : requiresReference,
					active == null ? before.active() : active);
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(HttpStatus.CONFLICT, DUPLICATE);
		}
		audit(actor, id, "updated", before.code());
		return view(find(id));
	}

	private MethodRow find(UUID id) {
		return repository.method(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El medio de pago no existe."));
	}

	private void audit(SonrisaUserDetails actor, UUID id, String action, String code) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("action", action);
		details.put("methodId", id.toString());
		details.put("code", code);
		audit.success(AuditEventType.FINANCE_PAYMENT_METHOD_CHANGED, actor, details);
	}

	private static MethodView view(MethodRow row) {
		return new MethodView(row.id(), row.code(), row.label(), row.active(), row.requiresReference(), row.createdAt());
	}

	private static void requireManage(SonrisaUserDetails actor) {
		if (!actor.permissions().contains("finance:config:manage")) {
			throw new AccessDeniedException("finance:config:manage");
		}
	}
}
