package com.sonrisa.catalog.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.catalog.persistence.ServiceFinanceRepository;
import com.sonrisa.catalog.persistence.ServiceFinanceRepository.ClassificationRow;
import com.sonrisa.catalog.persistence.ServiceFinanceRepository.PriceRow;
import com.sonrisa.catalog.persistence.ServiceRepository;
import com.sonrisa.finance.catalog.application.ServiceCategoryService;
import com.sonrisa.finance.shared.FinanceAudit;
import com.sonrisa.finance.shared.FinanceClock;
import com.sonrisa.finance.shared.FinanceException;
import com.sonrisa.finance.shared.FinanceMoney;
import com.sonrisa.finance.shared.FinanceText;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.shared.web.ApiException;

/**
 * Tariffs of the services with history and validation (RF-083..RF-088). A tariff is proposed (PENDIENTE_VALIDACION), then
 * validated or rejected exactly once by a user with {@code finance:tariff:validate}; the history is never rewritten and a
 * change never alters an order already created (orders keep their own snapshot). The tariff in force is the latest VALIDADA whose
 * validity has started (clinic time zone). The columns {@code service.reference_price/price_type} of the existing catalog screen
 * follow the tariff in force whenever a tariff is validated and its validity has started.
 */
@Service
public class TariffService {

	public static final String DIRECT_UPDATE_REASON = "Actualización directa del catálogo";
	private static final Set<String> PRICE_TYPES = Set.of("FIXED", "FROM", "PER_UNIT", "PER_SESSION", "VARIABLE");
	private static final BigDecimal MAX_TARIFF = new BigDecimal("9999999999.99");

	public record PriceView(UUID id, UUID serviceId, String priceType, String amount, String status, LocalDate validFrom, String reason,
			String proposedByName, Instant proposedAt, String decidedByName, Instant decidedAt, String decisionReason) {
	}

	public record CurrentPrice(String amount, String priceType, LocalDate validFrom) {
	}

	/** The tariff in force, for other modules (a validated tariff is required to use a service in an order). */
	public record CurrentTariff(UUID priceId, String priceType, BigDecimal amount, LocalDate validFrom) {
	}

	/** What the list of services adds to every service (RF-083, RF-088). */
	public record ServiceFinance(CurrentPrice currentPrice, int pendingPrices, UUID parentServiceId, String categoryCode) {
	}

	public record ProposeCommand(String priceType, String amount, LocalDate validFrom, String reason, boolean validate) {
	}

	private final ServiceFinanceRepository repository;
	private final ServiceRepository services;
	private final ServiceCategoryService categories;
	private final FinanceMoney money;
	private final FinanceClock clock;
	private final FinanceAudit audit;

	TariffService(ServiceFinanceRepository repository, ServiceRepository services, ServiceCategoryService categories,
			FinanceMoney money, FinanceClock clock, FinanceAudit audit) {
		this.repository = repository;
		this.services = services;
		this.categories = categories;
		this.money = money;
		this.clock = clock;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	public List<PriceView> history(UUID serviceId) {
		requireService(serviceId);
		return repository.history(serviceId).stream().map(this::view).toList();
	}

	@Transactional
	public PriceView propose(SonrisaUserDetails actor, UUID serviceId, ProposeCommand cmd) {
		boolean canValidate = actor.permissions().contains("finance:tariff:validate");
		if (!canValidate && !actor.permissions().contains("finance:tariff:propose")) {
			throw new AccessDeniedException("finance:tariff:propose");
		}
		if (cmd.validate() && !canValidate) {
			throw new AccessDeniedException("finance:tariff:validate");
		}
		requireService(serviceId);
		String type = cmd.priceType() == null ? "" : cmd.priceType().strip();
		if (!PRICE_TYPES.contains(type)) {
			throw FinanceException.invalid("El tipo de precio no es válido.");
		}
		BigDecimal amount = money.parsePositive(cmd.amount(), "El valor de la tarifa");
		// service.reference_price is numeric(12,2): reject what the column cannot hold instead of failing with a 500.
		if (amount.compareTo(MAX_TARIFF) > 0) {
			throw FinanceException.invalid("El valor de la tarifa no puede superar 9999999999.99.");
		}
		LocalDate today = clock.today();
		LocalDate validFrom = cmd.validFrom() == null ? today : cmd.validFrom();
		if (validFrom.isBefore(today)) {
			throw FinanceException.invalid("La vigencia de la tarifa no puede ser anterior a hoy.");
		}
		String reason = FinanceText.required(cmd.reason(), 300, "El motivo");
		UUID id = UUID.randomUUID();
		if (cmd.validate()) {
			repository.insertValidated(id, serviceId, type, amount, validFrom, reason, actor.id());
			syncReference(serviceId, today);
			auditPrice(AuditEventType.FINANCE_TARIFF_VALIDATED, actor, serviceId, id, type, amount, validFrom, "proposal_validated");
		}
		else {
			repository.insertProposal(id, serviceId, type, amount, validFrom, reason, actor.id());
			auditPrice(AuditEventType.FINANCE_TARIFF_PROPOSED, actor, serviceId, id, type, amount, validFrom, null);
		}
		return view(repository.findPrice(serviceId, id).orElseThrow());
	}

	@Transactional
	public PriceView validate(SonrisaUserDetails actor, UUID serviceId, UUID priceId) {
		requireValidate(actor);
		PriceRow row = decidable(serviceId, priceId);
		repository.decide(priceId, "VALIDADA", actor.id(), null);
		syncReference(serviceId, clock.today());
		auditPrice(AuditEventType.FINANCE_TARIFF_VALIDATED, actor, serviceId, priceId, row.priceType(), row.amount(), row.validFrom(),
				"validated");
		return view(repository.findPrice(serviceId, priceId).orElseThrow());
	}

	@Transactional
	public PriceView reject(SonrisaUserDetails actor, UUID serviceId, UUID priceId, String reason) {
		requireValidate(actor);
		String clean = FinanceText.required(reason, 300, "El motivo del rechazo");
		PriceRow row = decidable(serviceId, priceId);
		repository.decide(priceId, "RECHAZADA", actor.id(), clean);
		auditPrice(AuditEventType.FINANCE_TARIFF_REJECTED, actor, serviceId, priceId, row.priceType(), row.amount(), row.validFrom(),
				"rejected");
		return view(repository.findPrice(serviceId, priceId).orElseThrow());
	}

	/**
	 * A direct update of the catalog price ({@code PUT /api/services/{id}}) never skips the history: it leaves a VALIDADA row valid
	 * from today with the actor and a fixed reason. Called by the catalog inside its own transaction.
	 */
	@Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
	public void recordDirectUpdate(SonrisaUserDetails actor, UUID serviceId, String priceType, BigDecimal amount) {
		UUID id = UUID.randomUUID();
		LocalDate today = clock.today();
		repository.insertValidated(id, serviceId, priceType, amount, today, DIRECT_UPDATE_REASON, actor.id());
		auditPrice(AuditEventType.FINANCE_TARIFF_VALIDATED, actor, serviceId, id, priceType, amount, today, "catalog_update");
	}

	/** The tariff in force today, if any. */
	@Transactional(readOnly = true)
	public Optional<CurrentTariff> currentTariff(UUID serviceId) {
		return repository.current(serviceId, clock.today())
				.map(p -> new CurrentTariff(p.id(), p.priceType(), p.amount(), p.validFrom()));
	}

	@Transactional(readOnly = true)
	public Map<UUID, ServiceFinance> overview(Collection<UUID> serviceIds, boolean withPrices) {
		LocalDate today = clock.today();
		Map<UUID, PriceRow> current = new HashMap<>();
		Map<UUID, Integer> pending = withPrices ? repository.pendingCounts(serviceIds) : Map.of();
		if (withPrices) {
			repository.currentOf(serviceIds, today).forEach(p -> current.put(p.serviceId(), p));
		}
		Map<UUID, ServiceFinance> result = new LinkedHashMap<>();
		for (ClassificationRow c : repository.classifications(serviceIds)) {
			PriceRow price = current.get(c.serviceId());
			result.put(c.serviceId(), new ServiceFinance(
					price == null ? null : new CurrentPrice(money.format(price.amount()), price.priceType(), price.validFrom()),
					pending.getOrDefault(c.serviceId(), 0), c.parentServiceId(), c.categoryCode()));
		}
		return result;
	}

	/** Classification of a service: optional category (by code) and optional parent service (one level, RF-083). */
	@Transactional
	public ServiceFinance classify(SonrisaUserDetails actor, UUID serviceId, String categoryCode, UUID parentServiceId) {
		requireService(serviceId);
		UUID categoryId = null;
		if (categoryCode != null && !categoryCode.isBlank()) {
			categoryId = categories.requireActiveByCode(categoryCode).id();
		}
		if (parentServiceId != null) {
			if (parentServiceId.equals(serviceId)) {
				throw FinanceException.invalid("Un servicio no puede ser su propio servicio padre.");
			}
			requireService(parentServiceId);
			if (repository.parentOf(parentServiceId).isPresent()) {
				throw FinanceException.invalid("El servicio padre no puede ser, a su vez, un servicio hijo.");
			}
			if (repository.hasChildren(serviceId)) {
				throw FinanceException.invalid("Un servicio con servicios hijos no puede tener servicio padre.");
			}
		}
		repository.classify(serviceId, categoryId, parentServiceId);
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("area", "service_classification");
		details.put("action", "classified");
		details.put("serviceId", serviceId.toString());
		details.put("categoryCode", categoryCode == null || categoryCode.isBlank() ? null : categoryCode.strip().toUpperCase());
		details.put("parentServiceId", parentServiceId == null ? null : parentServiceId.toString());
		audit.success(AuditEventType.FINANCE_CONFIG_CHANGED, actor, details);
		return overview(List.of(serviceId), false).get(serviceId);
	}

	// ---- internals -------------------------------------------------------------------------------------------------

	private PriceRow decidable(UUID serviceId, UUID priceId) {
		requireService(serviceId);
		String status = repository.lockStatus(serviceId, priceId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La tarifa no existe."));
		if (!"PENDIENTE_VALIDACION".equals(status)) {
			throw new FinanceException(HttpStatus.CONFLICT, "ALREADY_DECIDED", "La tarifa ya fue validada o rechazada.");
		}
		return repository.findPrice(serviceId, priceId).orElseThrow();
	}

	/** The compatibility columns of the catalog follow the tariff in force. */
	private void syncReference(UUID serviceId, LocalDate today) {
		repository.current(serviceId, today).ifPresent(p -> repository.syncReference(serviceId, p.priceType(), p.amount()));
	}

	private void requireService(UUID serviceId) {
		if (services.find(serviceId).isEmpty()) {
			throw new ApiException(HttpStatus.NOT_FOUND, "El servicio no existe.");
		}
	}

	private static void requireValidate(SonrisaUserDetails actor) {
		if (!actor.permissions().contains("finance:tariff:validate")) {
			throw new AccessDeniedException("finance:tariff:validate");
		}
	}

	private PriceView view(PriceRow p) {
		return new PriceView(p.id(), p.serviceId(), p.priceType(), money.format(p.amount()), p.status(), p.validFrom(), p.reason(),
				p.proposedByName(), p.proposedAt(), p.decidedByName(), p.decidedAt(), p.decisionReason());
	}

	private void auditPrice(AuditEventType type, SonrisaUserDetails actor, UUID serviceId, UUID priceId, String priceType,
			BigDecimal amount, LocalDate validFrom, String via) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("area", "service_price");
		details.put("serviceId", serviceId.toString());
		details.put("priceId", priceId.toString());
		details.put("priceType", priceType);
		details.put("amount", money.format(amount));
		details.put("validFrom", validFrom.toString());
		if (via != null) {
			details.put("via", via);
		}
		audit.success(type, actor, details);
	}
}
