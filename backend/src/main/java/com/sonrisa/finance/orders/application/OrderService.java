package com.sonrisa.finance.orders.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.catalog.application.CatalogService;
import com.sonrisa.catalog.application.ServiceSummary;
import com.sonrisa.catalog.application.TariffService;
import com.sonrisa.catalog.application.TariffService.CurrentTariff;
import com.sonrisa.finance.orders.domain.OrderStatus;
import com.sonrisa.finance.orders.domain.OrderViews.AdjustmentView;
import com.sonrisa.finance.orders.domain.OrderViews.Dates;
import com.sonrisa.finance.orders.domain.OrderViews.EventView;
import com.sonrisa.finance.orders.domain.OrderViews.ItemView;
import com.sonrisa.finance.orders.domain.OrderViews.OrderView;
import com.sonrisa.finance.orders.domain.PaymentsDisposition;
import com.sonrisa.finance.orders.persistence.OrderRepository;
import com.sonrisa.finance.orders.persistence.OrderRepository.AdjustmentRow;
import com.sonrisa.finance.orders.persistence.OrderRepository.EventRow;
import com.sonrisa.finance.orders.persistence.OrderRepository.ItemRow;
import com.sonrisa.finance.orders.persistence.OrderRepository.NewItem;
import com.sonrisa.finance.orders.persistence.OrderRepository.OrderRow;
import com.sonrisa.finance.orders.persistence.OrderRepository.TreatmentLink;
import com.sonrisa.finance.shared.FinanceAudit;
import com.sonrisa.finance.shared.FinanceClock;
import com.sonrisa.finance.shared.FinanceException;
import com.sonrisa.finance.shared.FinanceMoney;
import com.sonrisa.finance.shared.FinanceSettings;
import com.sonrisa.finance.shared.FinanceText;
import com.sonrisa.finance.shared.IdempotencyGuard;
import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.patient.application.PatientService;
import com.sonrisa.shared.web.ApiException;

/**
 * Work orders (RF-090..RF-098). The agreed value lives in the order; it is derived (items plus or minus adjustments), never
 * overwritten (RF-095); the state moves only through the transitions of table 13.3.1 and every change leaves an immutable event.
 * Every operation locks the order row, so concurrent changes on one order are serialized. The payments of F2 plug in through
 * {@link OrderPaymentsPort}. Authorization is enforced by the controller ({@code finance:read} / {@code finance:order:write}) and
 * repeated here for writes.
 */
@Service
public class OrderService {

	private static final int MAX_ITEMS = 50;
	private static final int MAX_QUANTITY = 1000;
	private static final int LIST_LIMIT = 200;
	/** Largest agreed value: amounts are numeric(14,2) and an order never exceeds 12 integer digits. */
	private static final BigDecimal MAX_AGREED = new BigDecimal("999999999999.99");

	public record ItemCommand(UUID serviceId, String description, Integer quantity, String unitAmount, String reason) {
	}

	public record CreateCommand(UUID patientId, UUID treatmentItemId, String description, String source, String externalRef,
			LocalDate expectedDeliveryOn, List<ItemCommand> items, String idempotencyKey) {
	}

	public record TransitionCommand(String toStatus, String reason, Instant occurredAt, String receivedByName, String deliveredByName,
			boolean confirmDeliveryWithBalance, LocalDate expectedDeliveryOn) {
	}

	public record Created(OrderView order, boolean created) {
	}

	private final OrderRepository repository;
	private final PatientService patients;
	private final CatalogService catalog;
	private final TariffService tariffs;
	private final FinanceMoney money;
	private final FinanceSettings settings;
	private final FinanceClock clock;
	private final FinanceAudit audit;
	private final ObjectProvider<OrderPaymentsPort> paymentsPort;
	private final IdempotencyGuard idempotency;

	OrderService(OrderRepository repository, PatientService patients, CatalogService catalog, TariffService tariffs,
			FinanceMoney money, FinanceSettings settings, FinanceClock clock, FinanceAudit audit,
			ObjectProvider<OrderPaymentsPort> paymentsPort, IdempotencyGuard idempotency) {
		this.idempotency = idempotency;
		this.repository = repository;
		this.patients = patients;
		this.catalog = catalog;
		this.tariffs = tariffs;
		this.money = money;
		this.settings = settings;
		this.clock = clock;
		this.audit = audit;
		this.paymentsPort = paymentsPort;
	}

	// ---- reads -----------------------------------------------------------------------------------------------------

	@Transactional(readOnly = true)
	public OrderView get(UUID id) {
		return views(List.of(id)).stream().findFirst().orElseThrow(OrderService::notFound);
	}

	@Transactional(readOnly = true)
	public List<OrderView> list(UUID patientId, String status) {
		String filter = null;
		if (status != null && !status.isBlank()) {
			filter = OrderStatus.parse(status).orElseThrow(() -> FinanceException.invalid("El estado de la orden no es válido.")).name();
		}
		if (patientId != null && !patients.briefs(List.of(patientId)).containsKey(patientId)) {
			throw new ApiException(HttpStatus.NOT_FOUND, "El paciente no existe.");
		}
		return views(repository.list(patientId, filter, LIST_LIMIT));
	}

	// ---- create ----------------------------------------------------------------------------------------------------

	@Transactional
	public Created create(SonrisaUserDetails actor, CreateCommand cmd) {
		requireOrderWrite(actor);
		if (cmd.patientId() == null) {
			throw FinanceException.invalid("El paciente es obligatorio.");
		}
		patients.requireActive(cmd.patientId());
		String key = FinanceText.required(cmd.idempotencyKey(), 80, "La clave de idempotencia");
		idempotency.lock("order", cmd.patientId(), key);
		Optional<UUID> existing = repository.findIdByKey(cmd.patientId(), key);
		if (existing.isPresent()) {
			return replay(actor, cmd, existing.get());
		}
		String description = FinanceText.required(cmd.description(), 300, "La descripción");
		String source = cmd.source() == null || cmd.source().isBlank() ? "MANUAL" : cmd.source().strip();
		if (!source.equals("MANUAL") && !source.equals("EXTERNAL")) {
			throw FinanceException.invalid("El origen de la orden no es válido (MANUAL o EXTERNAL).");
		}
		String externalRef = FinanceText.optional(cmd.externalRef(), 80, "La referencia externa");
		if (cmd.items() == null || cmd.items().isEmpty() || cmd.items().size() > MAX_ITEMS) {
			throw FinanceException.invalid("La orden debe tener entre 1 y " + MAX_ITEMS + " ítems.");
		}
		TreatmentLink link = null;
		if (cmd.treatmentItemId() != null) {
			link = repository.treatmentLink(cmd.patientId(), cmd.treatmentItemId())
					.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El ítem del plan de tratamiento no existe."));
		}
		List<NewItem> items = new ArrayList<>();
		BigDecimal total = BigDecimal.ZERO;
		int seq = 1;
		for (ItemCommand item : cmd.items()) {
			NewItem prepared = prepareItem(item, seq++);
			items.add(prepared);
			total = total.add(prepared.unitAmount().multiply(BigDecimal.valueOf(prepared.quantity())));
		}
		if (total.compareTo(MAX_AGREED) > 0) {
			throw FinanceException.invalid("El valor acordado de la orden excede el máximo admitido.");
		}
		LocalDate expected = cmd.expectedDeliveryOn();
		UUID id = UUID.randomUUID();
		Optional<String> number = repository.insertOrder(id, cmd.patientId(), link, description, source, externalRef, key, expected,
				actor.id());
		if (number.isEmpty()) {
			// unreachable while the advisory lock holds; kept as the last line of defence
			return replay(actor, cmd, repository.findIdByKey(cmd.patientId(), key).orElseThrow());
		}
		for (NewItem item : items) {
			repository.insertItem(id, item);
		}
		repository.insertEvent(id, "CREATED", null, null, null, null, clock.now(), actor.id());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("orderId", id.toString());
		details.put("number", number.get());
		details.put("patientId", cmd.patientId().toString());
		details.put("items", items.size());
		details.put("agreedAmount", money.format(total));
		details.put("source", source);
		audit.success(AuditEventType.FINANCE_ORDER_CREATED, actor, details);
		return new Created(get(id), true);
	}

	/**
	 * The key already exists: same content returns the original order; different content is a 409 and changes nothing. The items are
	 * compared in order by service, quantity and unit amount (and the description / reason when the request states them).
	 */
	private Created replay(SonrisaUserDetails actor, CreateCommand cmd, UUID existingId) {
		OrderRow stored = repository.find(existingId).orElseThrow(OrderService::notFound);
		String source = cmd.source() == null || cmd.source().isBlank() ? "MANUAL" : cmd.source().strip();
		boolean same = Objects.equals(FinanceText.optional(cmd.description(), 300, "La descripción"), stored.description())
				&& source.equals(stored.source())
				&& Objects.equals(FinanceText.optional(cmd.externalRef(), 80, "La referencia externa"), stored.externalRef())
				&& Objects.equals(cmd.expectedDeliveryOn(), stored.expectedDeliveryOn())
				&& Objects.equals(cmd.treatmentItemId(), stored.treatmentItemId());
		List<ItemRow> items = repository.items(List.of(existingId));
		List<ItemCommand> requested = cmd.items() == null ? List.of() : cmd.items();
		same = same && requested.size() == items.size();
		for (int i = 0; same && i < items.size(); i++) {
			ItemCommand want = requested.get(i);
			ItemRow have = items.get(i);
			if (want == null) {
				same = false;
				break;
			}
			String description = FinanceText.optional(want.description(), 300, "La descripción del ítem");
			String reason = FinanceText.optional(want.reason(), 300, "El motivo del precio personalizado");
			same = Objects.equals(want.serviceId(), have.serviceId())
					&& (want.quantity() == null ? 1 : want.quantity()) == have.quantity()
					&& IdempotencyGuard.same(money.parsePositive(want.unitAmount(), "El valor unitario"), have.unitAmount())
					&& (description == null || description.equals(have.description()))
					&& (reason == null || "CATALOG".equals(have.priceSource()) || reason.equals(have.customReason()));
		}
		if (!same) {
			Map<String, Object> details = new LinkedHashMap<>();
			details.put("patientId", cmd.patientId().toString());
			throw idempotency.mismatch(actor, AuditEventType.FINANCE_ORDER_CREATED, existingId, details);
		}
		return new Created(get(existingId), false);
	}

	private NewItem prepareItem(ItemCommand item, int seq) {
		if (item == null) {
			throw FinanceException.invalid("Cada ítem debe indicar su valor.");
		}
		int quantity = item.quantity() == null ? 1 : item.quantity();
		if (quantity < 1 || quantity > MAX_QUANTITY) {
			throw FinanceException.invalid("La cantidad de cada ítem debe estar entre 1 y " + MAX_QUANTITY + ".");
		}
		BigDecimal unit = money.parsePositive(item.unitAmount(), "El valor unitario");
		String reason = FinanceText.optional(item.reason(), 300, "El motivo del precio personalizado");
		String description = FinanceText.optional(item.description(), 300, "La descripción del ítem");
		UUID serviceId = item.serviceId();
		if (serviceId == null) {
			if (description == null) {
				throw FinanceException.invalid("Un ítem sin servicio del catálogo debe tener descripción.");
			}
			if (reason == null) {
				throw FinanceException.invalid("Un ítem sin servicio del catálogo es de precio personalizado y exige un motivo.");
			}
			return new NewItem(UUID.randomUUID(), seq, null, description, quantity, unit, null, "CUSTOM", reason);
		}
		ServiceSummary service = catalog.requireActive(serviceId);
		CurrentTariff tariff = tariffs.currentTariff(serviceId).orElseThrow(() -> new FinanceException(HttpStatus.UNPROCESSABLE_ENTITY,
				"TARIFF_NOT_VALIDATED", "El servicio «" + service.name() + "» no tiene una tarifa validada vigente."));
		String itemDescription = description == null ? service.name() : description;
		if (unit.compareTo(tariff.amount()) == 0) {
			return new NewItem(UUID.randomUUID(), seq, serviceId, itemDescription, quantity, unit, tariff.amount(), "CATALOG", null);
		}
		if (reason == null) {
			throw FinanceException.invalid("El valor unitario difiere de la tarifa vigente: indique el motivo del precio personalizado.");
		}
		return new NewItem(UUID.randomUUID(), seq, serviceId, itemDescription, quantity, unit, tariff.amount(), "CUSTOM", reason);
	}

	// ---- adjustments -----------------------------------------------------------------------------------------------

	@Transactional
	public OrderView adjust(SonrisaUserDetails actor, UUID orderId, String kind, String amountRaw, String reasonRaw) {
		requireOrderWrite(actor);
		String cleanKind = kind == null ? "" : kind.strip();
		if (!cleanKind.equals("INCREASE") && !cleanKind.equals("DECREASE")) {
			throw FinanceException.invalid("El tipo de ajuste no es válido (INCREASE o DECREASE).");
		}
		BigDecimal amount = money.parsePositive(amountRaw, "El valor del ajuste");
		String reason = FinanceText.required(reasonRaw, 300, "El motivo del ajuste");
		OrderRow order = lockOrder(orderId);
		if (OrderStatus.valueOf(order.status()).isFinal()) {
			throw new FinanceException(HttpStatus.CONFLICT, "ORDER_FINAL", "La orden está en un estado final y no admite ajustes.");
		}
		BigDecimal before = repository.agreedAmount(orderId);
		BigDecimal after = cleanKind.equals("INCREASE") ? before.add(amount) : before.subtract(amount);
		if (after.signum() < 0) {
			throw FinanceException.invalid("El ajuste dejaría el valor acordado por debajo de cero.");
		}
		if (after.compareTo(MAX_AGREED) > 0) {
			throw FinanceException.invalid("El ajuste dejaría el valor acordado por encima del máximo admitido (" + MAX_AGREED.toPlainString() + ").");
		}
		BigDecimal applied = applied(orderId);
		if (after.compareTo(applied) < 0) {
			throw FinanceException.invalid("El ajuste dejaría el valor acordado por debajo de los pagos aplicados a la orden.");
		}
		repository.insertAdjustment(UUID.randomUUID(), orderId, cleanKind, amount, reason, actor.id());
		repository.insertEvent(orderId, "ADJUSTED", null, null, reason, null, clock.now(), actor.id());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("orderId", orderId.toString());
		details.put("number", order.number());
		details.put("kind", cleanKind);
		details.put("amount", money.format(amount));
		details.put("agreedBefore", money.format(before));
		details.put("agreedAfter", money.format(after));
		audit.success(AuditEventType.FINANCE_ORDER_ADJUSTED, actor, details);
		return get(orderId);
	}

	// ---- transitions -----------------------------------------------------------------------------------------------

	@Transactional
	public OrderView transition(SonrisaUserDetails actor, UUID orderId, TransitionCommand cmd) {
		requireOrderWrite(actor);
		OrderStatus target = OrderStatus.parse(cmd.toStatus())
				.orElseThrow(() -> FinanceException.invalid("El estado de destino no es válido."));
		OrderRow order = lockOrder(orderId);
		OrderStatus from = OrderStatus.valueOf(order.status());
		if (target == OrderStatus.CANCELADA) {
			throw FinanceException.invalid("Para cancelar la orden use la operación de cancelación (exige motivo).");
		}
		if (!from.allows(target)) {
			throw reject(actor, order, from, target, "INVALID_TRANSITION", new FinanceException(HttpStatus.UNPROCESSABLE_ENTITY,
					"INVALID_TRANSITION", "La transición de «" + from + "» a «" + target + "» no está permitida."));
		}
		String reason = FinanceText.optional(cmd.reason(), 300, "El motivo");
		if (from == OrderStatus.RECIBIDA_LABORATORIO && target == OrderStatus.EN_LABORATORIO && reason == null) {
			throw FinanceException.invalid("El reenvío al laboratorio exige un motivo.");
		}
		Instant now = clock.now();
		Instant at = cmd.occurredAt() == null ? now : cmd.occurredAt();
		if (at.isAfter(now)) {
			throw FinanceException.invalid("La fecha del evento no puede ser futura.");
		}
		String receivedBy = FinanceText.optional(cmd.receivedByName(), 150, "Quien recibe");
		String deliveredBy = FinanceText.optional(cmd.deliveredByName(), 150, "Quien entrega");
		Instant impression = null;
		Instant sent = null;
		Instant received = null;
		Instant delivered = null;
		switch (target) {
			case IMPRESION_REALIZADA -> impression = at;
			case EN_LABORATORIO -> sent = at;
			case RECIBIDA_LABORATORIO -> received = at;
			case ENTREGADA -> {
				if (receivedBy == null) {
					throw FinanceException.invalid("La entrega exige indicar quién recibe.");
				}
				if (deliveredBy == null) {
					deliveredBy = actor.displayName();
				}
				delivered = at;
				BigDecimal outstanding = repository.agreedAmount(orderId).subtract(applied(orderId));
				try {
					DeliveryPolicy.check(settings.deliveryWithBalance(), outstanding, cmd.confirmDeliveryWithBalance(),
							money.format(outstanding));
				}
				catch (FinanceException ex) {
					throw reject(actor, order, from, target, ex.code(), ex);
				}
			}
			default -> {
			}
		}
		repository.updateState(orderId, target.name(), impression, sent, received, cmd.expectedDeliveryOn(), delivered, deliveredBy,
				receivedBy);
		repository.insertEvent(orderId, "TRANSITION", from.name(), target.name(), reason, null, at, actor.id());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("orderId", orderId.toString());
		details.put("number", order.number());
		details.put("from", from.name());
		details.put("to", target.name());
		if (target == OrderStatus.ENTREGADA && cmd.confirmDeliveryWithBalance()) {
			details.put("deliveredWithConfirmedBalance", true);
		}
		audit.success(AuditEventType.FINANCE_ORDER_TRANSITIONED, actor, details);
		return get(orderId);
	}

	// ---- cancellation ----------------------------------------------------------------------------------------------

	@Transactional
	public OrderView cancel(SonrisaUserDetails actor, UUID orderId, String reasonRaw, String dispositionRaw) {
		requireOrderWrite(actor);
		String reason = FinanceText.required(reasonRaw, 300, "El motivo de la cancelación");
		PaymentsDisposition disposition = null;
		if (dispositionRaw != null && !dispositionRaw.isBlank()) {
			disposition = PaymentsDisposition.parse(dispositionRaw).orElseThrow(
					() -> FinanceException.invalid("El tratamiento de los pagos no es válido (CREDIT, REFUND o RETAIN)."));
		}
		OrderRow order = lockOrder(orderId);
		OrderStatus from = OrderStatus.valueOf(order.status());
		if (!from.allows(OrderStatus.CANCELADA)) {
			throw reject(actor, order, from, OrderStatus.CANCELADA, "INVALID_TRANSITION", new FinanceException(
					HttpStatus.UNPROCESSABLE_ENTITY, "INVALID_TRANSITION",
					"La orden en estado «" + from + "» no puede cancelarse."));
		}
		BigDecimal applied = applied(orderId);
		PaymentsDisposition applying = null;
		if (applied.signum() > 0) {
			if (disposition == null) {
				throw reject(actor, order, from, OrderStatus.CANCELADA, "PAYMENTS_DISPOSITION_REQUIRED", new FinanceException(
						HttpStatus.UNPROCESSABLE_ENTITY, "PAYMENTS_DISPOSITION_REQUIRED",
						"La orden tiene pagos aplicados: indique qué hacer con ellos (CREDIT, REFUND o RETAIN)."));
			}
			applying = disposition;
			port().dispose(orderId, disposition, reason, actor);
		}
		Instant now = clock.now();
		repository.updateState(orderId, OrderStatus.CANCELADA.name(), null, null, null, null, null, null, null);
		repository.insertEvent(orderId, "CANCELLED", from.name(), OrderStatus.CANCELADA.name(), reason,
				applying == null ? null : applying.name(), now, actor.id());
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("orderId", orderId.toString());
		details.put("number", order.number());
		details.put("from", from.name());
		details.put("appliedAmount", money.format(applied));
		if (applying != null) {
			details.put("paymentsDisposition", applying.name());
		}
		audit.success(AuditEventType.FINANCE_ORDER_CANCELLED, actor, details);
		return get(orderId);
	}

	// ---- internals -------------------------------------------------------------------------------------------------

	private OrderPaymentsPort port() {
		return paymentsPort.getIfAvailable(() -> OrderPaymentsPort.NONE);
	}

	private BigDecimal applied(UUID orderId) {
		BigDecimal value = port().appliedAmount(orderId);
		return value == null ? BigDecimal.ZERO : value;
	}

	private OrderRow lockOrder(UUID orderId) {
		return repository.lock(orderId).orElseThrow(OrderService::notFound);
	}

	private static ApiException notFound() {
		return new ApiException(HttpStatus.NOT_FOUND, "La orden de trabajo no existe.");
	}

	/** Records the rejected attempt (outcome FAILURE, outside the rolled back transaction) and returns the error to throw. */
	private FinanceException reject(SonrisaUserDetails actor, OrderRow order, OrderStatus from, OrderStatus to, String code,
			FinanceException error) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("orderId", order.id().toString());
		details.put("number", order.number());
		details.put("from", from.name());
		details.put("to", to.name());
		details.put("code", code);
		audit.failure(to == OrderStatus.CANCELADA ? AuditEventType.FINANCE_ORDER_CANCELLED : AuditEventType.FINANCE_ORDER_TRANSITIONED,
				actor, details);
		return error;
	}

	private static void requireOrderWrite(SonrisaUserDetails actor) {
		if (!actor.permissions().contains("finance:order:write")) {
			throw new AccessDeniedException("finance:order:write");
		}
	}

	private List<OrderView> views(Collection<UUID> ids) {
		List<UUID> ordered = new ArrayList<>(ids);
		Map<UUID, OrderRow> rows = repository.findAll(ordered).stream().collect(Collectors.toMap(OrderRow::id, r -> r));
		Map<UUID, List<ItemRow>> items = repository.items(ordered).stream().collect(Collectors.groupingBy(ItemRow::orderId));
		Map<UUID, List<AdjustmentRow>> adjustments = repository.adjustments(ordered).stream()
				.collect(Collectors.groupingBy(AdjustmentRow::orderId));
		Map<UUID, List<EventRow>> events = repository.events(ordered).stream().collect(Collectors.groupingBy(EventRow::orderId));
		List<OrderView> result = new ArrayList<>();
		for (UUID id : ordered) {
			OrderRow row = rows.get(id);
			if (row == null) {
				continue;
			}
			List<ItemRow> itemRows = items.getOrDefault(id, List.of());
			List<AdjustmentRow> adjustmentRows = adjustments.getOrDefault(id, List.of());
			BigDecimal agreed = BigDecimal.ZERO;
			for (ItemRow i : itemRows) {
				agreed = agreed.add(i.unitAmount().multiply(BigDecimal.valueOf(i.quantity())));
			}
			for (AdjustmentRow a : adjustmentRows) {
				agreed = "INCREASE".equals(a.kind()) ? agreed.add(a.amount()) : agreed.subtract(a.amount());
			}
			BigDecimal applied = applied(id);
			result.add(new OrderView(row.id(), row.number(), row.patientId(), row.treatmentPlanId(), row.treatmentItemId(),
					row.treatmentItemName(), row.status(),
					row.description(), row.source(), row.externalRef(),
					itemRows.stream().map(this::itemView).toList(),
					adjustmentRows.stream().map(a -> new AdjustmentView(a.id(), a.kind(), money.format(a.amount()), a.reason(),
							a.actorName(), a.at())).toList(),
					money.format(agreed), money.format(applied), money.format(agreed.subtract(applied)),
					new Dates(row.impressionTakenAt(), row.sentToLabAt(), row.receivedFromLabAt(), row.expectedDeliveryOn(),
							row.deliveredAt(), row.deliveredByName(), row.receivedByName()),
					events.getOrDefault(id, List.of()).stream().map(e -> new EventView(e.kind(), e.fromStatus(), e.toStatus(),
							e.reason(), e.disposition(), e.actorName(), e.occurredAt(), e.at())).toList(),
					row.createdByName(), row.createdAt()));
		}
		return result;
	}

	private ItemView itemView(ItemRow i) {
		return new ItemView(i.id(), i.serviceId(), i.serviceName(), i.description(), i.quantity(), money.format(i.unitAmount()),
				money.format(i.referenceAmount()), i.priceSource(), i.customReason(),
				money.format(i.unitAmount().multiply(BigDecimal.valueOf(i.quantity()))));
	}
}
