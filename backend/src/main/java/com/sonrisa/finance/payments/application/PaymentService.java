package com.sonrisa.finance.payments.application;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.finance.payments.domain.PaymentViews.AccountView;
import com.sonrisa.finance.payments.domain.PaymentViews.AllocationView;
import com.sonrisa.finance.payments.domain.PaymentViews.BalanceDifference;
import com.sonrisa.finance.payments.domain.PaymentViews.Balances;
import com.sonrisa.finance.payments.domain.PaymentViews.MethodRef;
import com.sonrisa.finance.payments.domain.PaymentViews.OrderSummary;
import com.sonrisa.finance.payments.domain.PaymentViews.Payer;
import com.sonrisa.finance.payments.domain.PaymentViews.PaymentView;
import com.sonrisa.finance.payments.domain.PaymentViews.ReceiptAllocation;
import com.sonrisa.finance.payments.domain.PaymentViews.ReceiptView;
import com.sonrisa.finance.payments.domain.PaymentViews.ReversalView;
import com.sonrisa.finance.payments.persistence.PaymentRepository;
import com.sonrisa.finance.payments.persistence.PaymentRepository.AllocationRow;
import com.sonrisa.finance.payments.persistence.PaymentRepository.MethodRow;
import com.sonrisa.finance.payments.persistence.PaymentRepository.OrderLock;
import com.sonrisa.finance.payments.persistence.PaymentRepository.PatientIdentity;
import com.sonrisa.finance.payments.persistence.PaymentRepository.PaymentRow;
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
 * Payments, allocations, reversals, releases, refunds, receipts and the account of a patient (RF-099..RF-107, 13.4, 13.7, 13.9).
 *
 * <p>Every payment, reversal and refund writes exactly ONE cash movement in the same transaction (S11). Orders are locked
 * ({@code SELECT ... FOR UPDATE}) in ascending id order before any allocation and the payment is locked after them, so two
 * simultaneous payments cannot over-allocate an order (CA-55) and the operations cannot deadlock; the database repeats the same checks
 * in its guards. Rejected attempts (possible duplicate, over-payment, refund of applied money, ...) are audited with outcome FAILURE
 * outside the rolled back transaction. Audit details carry identifiers, amounts and types only.
 */
@Service
public class PaymentService {

	private static final int MAX_ALLOCATIONS = 50;
	private static final int LIST_LIMIT = 200;
	private static final String RECEIPT_NOTICE = "Comprobante interno de pago. No es un documento fiscal ni una factura.";

	public record PayerCommand(String type, String name, String document, String relationship) {
	}

	public record AllocationCommand(UUID orderId, String amount) {
	}

	public record CreateCommand(UUID patientId, String amount, Instant paidAt, UUID methodId, String reference, PayerCommand payer,
			List<AllocationCommand> allocations, String note, String idempotencyKey, boolean confirmPossibleDuplicate) {
	}

	public record RefundCommand(UUID paymentId, String amount, UUID methodId, String reference, String reason) {
	}

	public record Created(PaymentView payment, boolean created) {
	}

	private final PaymentRepository repository;
	private final PatientService patients;
	private final FinanceMoney money;
	private final FinanceSettings settings;
	private final FinanceClock clock;
	private final FinanceAudit audit;
	private final IdempotencyGuard idempotency;

	PaymentService(PaymentRepository repository, PatientService patients, FinanceMoney money, FinanceSettings settings,
			FinanceClock clock, FinanceAudit audit, IdempotencyGuard idempotency) {
		this.idempotency = idempotency;
		this.repository = repository;
		this.patients = patients;
		this.money = money;
		this.settings = settings;
		this.clock = clock;
		this.audit = audit;
	}

	// ---- reads -----------------------------------------------------------------------------------------------------

	@Transactional(readOnly = true)
	public PaymentView get(UUID id) {
		return views(List.of(find(id))).get(0);
	}

	@Transactional(readOnly = true)
	public ReceiptView receipt(UUID id) {
		PaymentRow payment = find(id);
		PaymentView view = views(List.of(payment)).get(0);
		PatientIdentity patient = repository.patientIdentity(payment.patientId())
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El paciente no existe."));
		String patientName = (patient.firstName() + " " + patient.lastName()).strip();
		String payerName = "OTHER".equals(payment.payerType()) ? payment.payerName() : patientName;
		List<ReceiptAllocation> allocations = view.allocations().stream().filter(a -> !a.released())
				.map(a -> new ReceiptAllocation(a.orderNumber(), a.amount())).toList();
		return new ReceiptView(payment.number(), payment.paidAt(), patientName, patient.documentType() + " " + patient.documentNumber(),
				money.format(payment.amount()), payment.methodLabel(), payment.reference(), payerName, allocations,
				payment.receivedByName(), payment.reversed() ? "REVERSED" : "ACTIVE", RECEIPT_NOTICE);
	}

	@Transactional(readOnly = true)
	public AccountView account(UUID patientId) {
		if (!patients.briefs(List.of(patientId)).containsKey(patientId)) {
			throw new ApiException(HttpStatus.NOT_FOUND, "El paciente no existe.");
		}
		var b = repository.balances(patientId);
		List<OrderSummary> orders = repository.orderSummaries(patientId, LIST_LIMIT).stream()
				.map(o -> new OrderSummary(o.id(), o.number(), o.status(), o.description(), money.format(o.agreed()),
						money.format(o.applied()), money.format(o.outstanding()), o.createdAt()))
				.toList();
		return new AccountView(patientId,
				new Balances(money.format(b.agreed()), money.format(b.received()), money.format(b.applied()), money.format(b.outstanding()),
						money.format(b.credit()), money.format(b.refunded())),
				orders, views(repository.paymentsOfPatient(patientId, LIST_LIMIT)));
	}

	// ---- register a payment ----------------------------------------------------------------------------------------

	@Transactional
	public Created create(SonrisaUserDetails actor, CreateCommand cmd) {
		require(actor, "finance:payment:write");
		if (cmd.patientId() == null) {
			throw FinanceException.invalid("El paciente es obligatorio.");
		}
		patients.requireActive(cmd.patientId());
		String key = FinanceText.required(cmd.idempotencyKey(), 80, "La clave de idempotencia");
		idempotency.lock("payment", cmd.patientId(), key);
		Optional<UUID> existing = repository.findIdByKey(cmd.patientId(), key);
		if (existing.isPresent()) {
			return replay(actor, cmd, existing.get());
		}
		BigDecimal amount = money.parsePositive(cmd.amount(), "El monto del pago");
		Instant now = clock.now();
		Instant paidAt = cmd.paidAt() == null ? now : cmd.paidAt();
		if (paidAt.isAfter(now)) {
			throw FinanceException.invalid("La fecha del pago no puede ser futura.");
		}
		MethodRow method = activeMethod(cmd.methodId());
		String reference = referenceFor(method, cmd.reference());
		Payer payer = payer(cmd.payer());
		String note = FinanceText.optional(cmd.note(), 300, "La nota");
		Map<UUID, BigDecimal> allocations = allocations(cmd.allocations(), false);
		BigDecimal assigned = sum(allocations.values());
		if (assigned.compareTo(amount) > 0) {
			throw FinanceException.invalid("La suma de las asignaciones excede el valor del pago.");
		}
		if (assigned.compareTo(amount) < 0 && !settings.allowCredit()) {
			throw FinanceException.invalid(
					"El pago debe asignarse por completo a una o varias órdenes de trabajo; el saldo a favor no está habilitado.");
		}
		if (!cmd.confirmPossibleDuplicate()) {
			Optional<UUID> duplicate = repository.findPossibleDuplicate(cmd.patientId(), amount, method.id(),
					settings.duplicateWindowMinutes());
			if (settings.duplicateWindowMinutes() > 0 && duplicate.isPresent()) {
				Map<String, Object> details = base(cmd.patientId(), amount);
				details.put("code", "POSSIBLE_DUPLICATE");
				details.put("similarPaymentId", duplicate.get().toString());
				audit.failure(AuditEventType.FINANCE_PAYMENT_RECORDED, actor, details);
				throw new FinanceException(HttpStatus.CONFLICT, "POSSIBLE_DUPLICATE",
						"Ya se registró un pago del mismo paciente, valor y medio hace pocos minutos. "
								+ "Si es un pago distinto, confirme el posible duplicado.");
			}
		}
		lockOrders(actor, cmd.patientId(), allocations, amount, AuditEventType.FINANCE_PAYMENT_RECORDED);
		UUID id = UUID.randomUUID();
		boolean inserted = repository.insertPayment(id, cmd.patientId(), amount, paidAt, method.id(), reference, payer.type(),
				payer.name(), payer.document(), payer.relationship(), actor.id(), note, key);
		if (!inserted) {
			// unreachable while the advisory lock holds; kept as the last line of defence
			return replay(actor, cmd, repository.findIdByKey(cmd.patientId(), key).orElseThrow());
		}
		repository.insertCashMovement("IN", "PAYMENT", id, amount, method.id(), paidAt, actor.id());
		insertAllocations(actor, id, cmd.patientId(), allocations, AuditEventType.FINANCE_PAYMENT_RECORDED);
		Map<String, Object> details = base(cmd.patientId(), amount);
		details.put("paymentId", id.toString());
		details.put("methodId", method.id().toString());
		details.put("payerType", payer.type());
		details.put("allocations", allocations.size());
		details.put("assigned", money.format(assigned));
		details.put("credit", money.format(amount.subtract(assigned)));
		if (cmd.confirmPossibleDuplicate()) {
			details.put("possibleDuplicateConfirmed", true);
		}
		audit.success(AuditEventType.FINANCE_PAYMENT_RECORDED, actor, details);
		return new Created(get(id), true);
	}

	/** The key already exists: same content returns the original payment; different content is a 409 and changes nothing. */
	private Created replay(SonrisaUserDetails actor, CreateCommand cmd, UUID existingId) {
		PaymentRow stored = find(existingId);
		boolean same = IdempotencyGuard.same(money.parsePositive(cmd.amount(), "El monto del pago"), stored.amount())
				&& Objects.equals(cmd.methodId(), stored.methodId())
				&& (cmd.paidAt() == null || IdempotencyGuard.same(cmd.paidAt(), stored.paidAt()))
				&& Objects.equals(FinanceText.optional(cmd.reference(), 80, "La referencia"), stored.reference())
				&& Objects.equals(FinanceText.optional(cmd.note(), 300, "La nota"), stored.note());
		if (same) {
			Payer payer = payer(cmd.payer());
			same = payer.type().equals(stored.payerType()) && Objects.equals(payer.name(), stored.payerName())
					&& Objects.equals(payer.document(), stored.payerDocument())
					&& Objects.equals(payer.relationship(), stored.payerRelationship());
		}
		if (same) {
			Map<UUID, BigDecimal> requested = allocations(cmd.allocations(), false);
			Map<UUID, BigDecimal> original = repository.creationAllocations(existingId);
			same = requested.size() == original.size() && requested.entrySet().stream()
					.allMatch(e -> original.containsKey(e.getKey()) && IdempotencyGuard.same(e.getValue(), original.get(e.getKey())));
		}
		if (!same) {
			throw idempotency.mismatch(actor, AuditEventType.FINANCE_PAYMENT_RECORDED, existingId, base(cmd.patientId(), stored.amount()));
		}
		return new Created(get(existingId), false);
	}

	// ---- apply existing credit -------------------------------------------------------------------------------------

	@Transactional
	public PaymentView allocate(SonrisaUserDetails actor, UUID paymentId, List<AllocationCommand> commands) {
		require(actor, "finance:payment:write");
		PaymentRow before = find(paymentId);
		Map<UUID, BigDecimal> allocations = allocations(commands, true);
		BigDecimal assigned = sum(allocations.values());
		lockOrders(actor, before.patientId(), allocations, null, AuditEventType.FINANCE_PAYMENT_ALLOCATED);
		repository.lockPayment(paymentId);
		PaymentRow payment = find(paymentId);
		if (payment.reversed()) {
			throw reject(actor, AuditEventType.FINANCE_PAYMENT_ALLOCATED, payment, "PAYMENT_REVERSED",
					new FinanceException(HttpStatus.CONFLICT, "PAYMENT_REVERSED", "El pago está anulado y no admite asignaciones."));
		}
		if (assigned.compareTo(payment.unapplied()) > 0) {
			throw reject(actor, AuditEventType.FINANCE_PAYMENT_ALLOCATED, payment, "PAYMENT_UNAPPLIED_EXCEEDED",
					new FinanceException(HttpStatus.CONFLICT, "PAYMENT_UNAPPLIED_EXCEEDED",
							"El valor asignado excede el dinero del pago que aún no está aplicado (" + money.format(payment.unapplied()) + ")."));
		}
		insertAllocations(actor, paymentId, payment.patientId(), allocations, AuditEventType.FINANCE_PAYMENT_ALLOCATED);
		Map<String, Object> details = base(payment.patientId(), payment.amount());
		details.put("paymentId", paymentId.toString());
		details.put("allocations", allocations.size());
		details.put("assigned", money.format(assigned));
		audit.success(AuditEventType.FINANCE_PAYMENT_ALLOCATED, actor, details);
		return get(paymentId);
	}

	// ---- reversal (RF-103, S6) -------------------------------------------------------------------------------------

	@Transactional
	public PaymentView reverse(SonrisaUserDetails actor, UUID paymentId, String reasonRaw) {
		require(actor, "finance:payment:void");
		String reason = FinanceText.required(reasonRaw, 300, "El motivo de la anulación");
		find(paymentId);
		repository.lockPayment(paymentId);
		PaymentRow payment = find(paymentId);
		if (payment.reversed()) {
			throw reject(actor, AuditEventType.FINANCE_PAYMENT_REVERSED, payment, "ALREADY_REVERSED",
					new FinanceException(HttpStatus.CONFLICT, "ALREADY_REVERSED", "El pago ya fue anulado."));
		}
		if (payment.refunded().signum() > 0) {
			throw reject(actor, AuditEventType.FINANCE_PAYMENT_REVERSED, payment, "HAS_REFUNDS",
					new FinanceException(HttpStatus.CONFLICT, "HAS_REFUNDS", "El pago tiene devoluciones registradas y no puede anularse."));
		}
		UUID reversalId = UUID.randomUUID();
		Instant now = clock.now();
		repository.insertReversal(reversalId, paymentId, reason, actor.id());
		repository.insertCashMovement("OUT", "PAYMENT_REVERSAL", reversalId, payment.amount(), payment.methodId(), now, actor.id());
		Map<String, Object> details = base(payment.patientId(), payment.amount());
		details.put("paymentId", paymentId.toString());
		details.put("reversalId", reversalId.toString());
		details.put("releasedFromOrders", money.format(payment.applied()));
		audit.success(AuditEventType.FINANCE_PAYMENT_REVERSED, actor, details);
		return get(paymentId);
	}

	// ---- release of an allocation ----------------------------------------------------------------------------------

	@Transactional
	public PaymentView release(SonrisaUserDetails actor, UUID paymentId, UUID allocationId, String reasonRaw) {
		require(actor, "finance:payment:void");
		String reason = FinanceText.required(reasonRaw, 300, "El motivo de la liberación");
		find(paymentId);
		repository.lockPayment(paymentId);
		PaymentRow payment = find(paymentId);
		AllocationRow allocation = repository.allocation(paymentId, allocationId)
				.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La asignación no existe."));
		if (allocation.released()) {
			throw reject(actor, AuditEventType.FINANCE_ALLOCATION_RELEASED, payment, "ALREADY_RELEASED",
					new FinanceException(HttpStatus.CONFLICT, "ALREADY_RELEASED", "La asignación ya fue liberada."));
		}
		if (payment.reversed()) {
			throw reject(actor, AuditEventType.FINANCE_ALLOCATION_RELEASED, payment, "PAYMENT_REVERSED",
					new FinanceException(HttpStatus.CONFLICT, "PAYMENT_REVERSED", "El pago está anulado: sus asignaciones ya no cuentan."));
		}
		repository.insertRelease(UUID.randomUUID(), allocationId, reason, actor.id());
		Map<String, Object> details = base(payment.patientId(), allocation.amount());
		details.put("paymentId", paymentId.toString());
		details.put("allocationId", allocationId.toString());
		details.put("orderId", allocation.orderId().toString());
		audit.success(AuditEventType.FINANCE_ALLOCATION_RELEASED, actor, details);
		return get(paymentId);
	}

	// ---- refund (only money not applied) ---------------------------------------------------------------------------

	@Transactional
	public PaymentView refund(SonrisaUserDetails actor, RefundCommand cmd) {
		require(actor, "finance:refund");
		if (cmd.paymentId() == null) {
			throw FinanceException.invalid("El pago es obligatorio.");
		}
		BigDecimal amount = money.parsePositive(cmd.amount(), "El monto de la devolución");
		String reason = FinanceText.required(cmd.reason(), 300, "El motivo de la devolución");
		MethodRow method = activeMethod(cmd.methodId());
		String reference = referenceFor(method, cmd.reference());
		find(cmd.paymentId());
		repository.lockPayment(cmd.paymentId());
		PaymentRow payment = find(cmd.paymentId());
		if (payment.reversed()) {
			throw reject(actor, AuditEventType.FINANCE_REFUND_RECORDED, payment, "PAYMENT_REVERSED",
					new FinanceException(HttpStatus.CONFLICT, "PAYMENT_REVERSED", "El pago está anulado y no admite devoluciones."));
		}
		if (amount.compareTo(payment.unapplied()) > 0) {
			throw reject(actor, AuditEventType.FINANCE_REFUND_RECORDED, payment, "REFUND_EXCEEDS_UNAPPLIED",
					new FinanceException(HttpStatus.CONFLICT, "REFUND_EXCEEDS_UNAPPLIED",
							"Solo puede devolverse dinero que no esté aplicado a una orden (disponible: "
									+ money.format(payment.unapplied()) + "). Para devolver dinero aplicado, libere antes la asignación."));
		}
		recordRefund(actor, payment, amount, method.id(), reference, reason);
		return get(payment.id());
	}

	/** Inserts the refund and its single cash movement; the caller holds the payment lock and has checked the amount. */
	public void recordRefund(SonrisaUserDetails actor, PaymentRow payment, BigDecimal amount, UUID methodId, String reference, String reason) {
		UUID refundId = UUID.randomUUID();
		Instant now = clock.now();
		try {
			repository.insertRefund(refundId, payment.id(), payment.patientId(), amount, methodId, reference, reason, now, actor.id());
		}
		catch (DataAccessException ex) {
			throw reject(actor, AuditEventType.FINANCE_REFUND_RECORDED, payment, "REFUND_EXCEEDS_UNAPPLIED",
					new FinanceException(HttpStatus.CONFLICT, "REFUND_EXCEEDS_UNAPPLIED",
							"Solo puede devolverse dinero que no esté aplicado a una orden."));
		}
		repository.insertCashMovement("OUT", "REFUND", refundId, amount, methodId, now, actor.id());
		Map<String, Object> details = base(payment.patientId(), amount);
		details.put("paymentId", payment.id().toString());
		details.put("refundId", refundId.toString());
		details.put("methodId", methodId.toString());
		audit.success(AuditEventType.FINANCE_REFUND_RECORDED, actor, details);
	}

	// ---- verification of balances (RF-130) -------------------------------------------------------------------------

	@Transactional
	public List<BalanceDifference> verifyBalances(SonrisaUserDetails actor, UUID patientId) {
		require(actor, "finance:payment:void");
		if (patientId != null && !patients.briefs(List.of(patientId)).containsKey(patientId)) {
			throw new ApiException(HttpStatus.NOT_FOUND, "El paciente no existe.");
		}
		List<BalanceDifference> differences = repository.verify(patientId).stream()
				.map(m -> new BalanceDifference(m.kind(), m.patientId(), m.orderId(), m.paymentId(),
						m.expected() == null ? null : money.format(m.expected()), m.actual() == null ? null : money.format(m.actual())))
				.toList();
		Map<String, Object> details = new LinkedHashMap<>();
		if (patientId != null) {
			details.put("patientId", patientId.toString());
		}
		details.put("differences", differences.size());
		audit.success(AuditEventType.FINANCE_BALANCES_VERIFIED, actor, details);
		return differences;
	}

	// ---- internals -------------------------------------------------------------------------------------------------

	private PaymentRow find(UUID id) {
		return repository.payment(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "El pago no existe."));
	}

	private MethodRow activeMethod(UUID methodId) {
		if (methodId == null) {
			throw FinanceException.invalid("El medio de pago es obligatorio.");
		}
		MethodRow method = repository.method(methodId)
				.orElseThrow(() -> FinanceException.invalid("El medio de pago no existe."));
		if (!method.active()) {
			throw FinanceException.invalid("El medio de pago está inactivo.");
		}
		return method;
	}

	private static String referenceFor(MethodRow method, String raw) {
		String reference = FinanceText.optional(raw, 80, "La referencia");
		if (method.requiresReference() && reference == null) {
			throw FinanceException.invalid("El medio de pago «" + method.label() + "» exige una referencia.");
		}
		return reference;
	}

	private static Payer payer(PayerCommand raw) {
		String type = raw == null || raw.type() == null || raw.type().isBlank() ? "PATIENT" : raw.type().strip();
		if (!type.equals("PATIENT") && !type.equals("OTHER")) {
			throw FinanceException.invalid("El tipo de pagador no es válido (PATIENT u OTHER).");
		}
		if (type.equals("PATIENT")) {
			return new Payer("PATIENT", null, null, null);
		}
		String name = FinanceText.required(raw.name(), 150, "El nombre del pagador");
		return new Payer("OTHER", name, FinanceText.optional(raw.document(), 40, "El documento del pagador"),
				FinanceText.optional(raw.relationship(), 60, "El parentesco del pagador"));
	}

	/** Parses and validates the allocations; keys in ascending order (the order the rows are locked in). */
	private Map<UUID, BigDecimal> allocations(List<AllocationCommand> commands, boolean required) {
		Map<UUID, BigDecimal> result = new TreeMap<>();
		if (commands == null || commands.isEmpty()) {
			if (required) {
				throw FinanceException.invalid("Indique al menos una asignación.");
			}
			return result;
		}
		if (commands.size() > MAX_ALLOCATIONS) {
			throw FinanceException.invalid("Un pago admite hasta " + MAX_ALLOCATIONS + " asignaciones.");
		}
		for (AllocationCommand command : commands) {
			if (command == null || command.orderId() == null) {
				throw FinanceException.invalid("Cada asignación debe indicar la orden.");
			}
			BigDecimal value = money.parsePositive(command.amount(), "El valor asignado");
			if (result.put(command.orderId(), value) != null) {
				throw FinanceException.invalid("Una orden no puede aparecer dos veces en las asignaciones.");
			}
		}
		return result;
	}

	/**
	 * Locks the orders in ascending id order and checks each allocation against what is left of the agreed value (CA-41, CA-55).
	 * An order of another patient is reported as not found.
	 */
	private void lockOrders(SonrisaUserDetails actor, UUID patientId, Map<UUID, BigDecimal> allocations, BigDecimal paymentAmount,
			AuditEventType auditType) {
		for (Map.Entry<UUID, BigDecimal> entry : allocations.entrySet()) {
			OrderLock order = repository.lockOrder(entry.getKey()).filter(o -> o.patientId().equals(patientId))
					.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "La orden de trabajo no existe."));
			if ("CANCELADA".equals(order.status())) {
				throw new FinanceException(HttpStatus.CONFLICT, "ORDER_FINAL", "La orden " + order.number() + " está cancelada y no recibe pagos.");
			}
			BigDecimal outstanding = order.agreed().subtract(order.applied());
			if (entry.getValue().compareTo(outstanding) > 0) {
				Map<String, Object> details = base(patientId, entry.getValue());
				details.put("code", "OVERPAYMENT");
				details.put("orderId", order.id().toString());
				details.put("outstanding", money.format(outstanding));
				audit.failure(auditType, actor, details);
				throw new FinanceException(HttpStatus.CONFLICT, "OVERPAYMENT", "El valor asignado a la orden " + order.number()
						+ " excede su saldo pendiente (" + money.format(outstanding) + ").");
			}
		}
	}

	private void insertAllocations(SonrisaUserDetails actor, UUID paymentId, UUID patientId, Map<UUID, BigDecimal> allocations,
			AuditEventType auditType) {
		for (Map.Entry<UUID, BigDecimal> entry : allocations.entrySet()) {
			try {
				repository.insertAllocation(UUID.randomUUID(), paymentId, entry.getKey(), patientId, entry.getValue(), actor.id());
			}
			catch (DataAccessException ex) {
				// the guards of the database are the last line of defence against an over-allocation
				Map<String, Object> details = base(patientId, entry.getValue());
				details.put("code", "OVERPAYMENT");
				details.put("orderId", entry.getKey().toString());
				audit.failure(auditType, actor, details);
				throw new FinanceException(HttpStatus.CONFLICT, "OVERPAYMENT", "La asignación excede el saldo disponible de la orden o del pago.");
			}
		}
	}

	private FinanceException reject(SonrisaUserDetails actor, AuditEventType type, PaymentRow payment, String code, FinanceException error) {
		Map<String, Object> details = base(payment.patientId(), payment.amount());
		details.put("paymentId", payment.id().toString());
		details.put("code", code);
		audit.failure(type, actor, details);
		return error;
	}

	private Map<String, Object> base(UUID patientId, BigDecimal amount) {
		Map<String, Object> details = new LinkedHashMap<>();
		details.put("patientId", patientId.toString());
		details.put("amount", money.format(amount));
		return details;
	}

	private static BigDecimal sum(Collection<BigDecimal> values) {
		return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
	}

	private static void require(SonrisaUserDetails actor, String permission) {
		if (!actor.permissions().contains(permission)) {
			throw new AccessDeniedException(permission);
		}
	}

	private List<PaymentView> views(List<PaymentRow> rows) {
		Map<UUID, List<AllocationRow>> allocations = repository.allocations(rows.stream().map(PaymentRow::id).toList()).stream()
				.collect(Collectors.groupingBy(AllocationRow::paymentId));
		List<PaymentView> result = new ArrayList<>();
		for (PaymentRow p : rows) {
			List<AllocationView> allocationViews = allocations.getOrDefault(p.id(), List.of()).stream()
					.map(a -> new AllocationView(a.id(), a.orderId(), a.orderNumber(), money.format(a.amount()), a.released())).toList();
			ReversalView reversal = p.reversed() ? new ReversalView(p.reversalReason(), p.reversedByName(), p.reversedAt()) : null;
			result.add(new PaymentView(p.id(), p.number(), p.patientId(), money.format(p.amount()), p.paidAt(),
					new MethodRef(p.methodId(), p.methodLabel()), p.reference(),
					new Payer(p.payerType(), p.payerName(), p.payerDocument(), p.payerRelationship()),
					p.reversed() ? "REVERSED" : "ACTIVE", money.format(p.applied()), money.format(p.refunded()),
					money.format(p.unapplied()), allocationViews, p.receivedByName(), p.note(), p.createdAt(), reversal));
		}
		return result;
	}
}
