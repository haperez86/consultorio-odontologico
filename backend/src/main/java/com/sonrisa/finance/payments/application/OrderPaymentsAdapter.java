package com.sonrisa.finance.payments.application;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import com.sonrisa.audit.domain.AuditEventType;
import com.sonrisa.finance.orders.application.OrderPaymentsPort;
import com.sonrisa.finance.orders.domain.PaymentsDisposition;
import com.sonrisa.finance.payments.persistence.PaymentRepository;
import com.sonrisa.finance.payments.persistence.PaymentRepository.ActiveAllocation;
import com.sonrisa.finance.payments.persistence.PaymentRepository.PaymentRow;
import com.sonrisa.finance.shared.FinanceAudit;
import com.sonrisa.finance.shared.FinanceMoney;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/**
 * The payments side of the {@link OrderPaymentsPort}: what is applied to an order and what happens to it when the order is cancelled
 * (RF-096). Both methods run inside the transaction of the order operation, with the order row already locked.
 *
 * <p>{@code CREDIT} releases the allocations (the money returns to its payments as credit); {@code REFUND} releases them and
 * refunds the released money with its cash movement, through the payment's own method; {@code RETAIN} touches nothing. Releasing and
 * refunding are payment-level decisions, so the actor needs {@code finance:payment:void} (and {@code finance:refund} for a refund)
 * on top of the permission to cancel orders.
 */
@Component
class OrderPaymentsAdapter implements OrderPaymentsPort {

	private final PaymentRepository repository;
	private final PaymentService payments;
	private final FinanceAudit audit;
	private final FinanceMoney money;

	OrderPaymentsAdapter(PaymentRepository repository, PaymentService payments, FinanceAudit audit, FinanceMoney money) {
		this.repository = repository;
		this.payments = payments;
		this.audit = audit;
		this.money = money;
	}

	@Override
	public BigDecimal appliedAmount(UUID orderId) {
		return repository.appliedToOrder(orderId);
	}

	@Override
	public void dispose(UUID orderId, PaymentsDisposition disposition, String reason, SonrisaUserDetails actor) {
		if (disposition == PaymentsDisposition.RETAIN) {
			return;
		}
		if (!actor.permissions().contains("finance:payment:void")) {
			throw new AccessDeniedException("finance:payment:void");
		}
		if (disposition == PaymentsDisposition.REFUND && !actor.permissions().contains("finance:refund")) {
			throw new AccessDeniedException("finance:refund");
		}
		Map<UUID, List<ActiveAllocation>> byPayment = new TreeMap<>();
		for (ActiveAllocation allocation : repository.activeAllocationsOfOrder(orderId)) {
			byPayment.computeIfAbsent(allocation.paymentId(), k -> new java.util.ArrayList<>()).add(allocation);
		}
		for (Map.Entry<UUID, List<ActiveAllocation>> entry : byPayment.entrySet()) {
			repository.lockPayment(entry.getKey());
			PaymentRow payment = repository.payment(entry.getKey()).orElseThrow();
			BigDecimal released = BigDecimal.ZERO;
			for (ActiveAllocation allocation : entry.getValue()) {
				repository.insertRelease(UUID.randomUUID(), allocation.id(), reason, actor.id());
				released = released.add(allocation.amount());
				Map<String, Object> details = new LinkedHashMap<>();
				details.put("patientId", payment.patientId().toString());
				details.put("paymentId", payment.id().toString());
				details.put("allocationId", allocation.id().toString());
				details.put("orderId", orderId.toString());
				details.put("amount", money.format(allocation.amount()));
				details.put("cause", "ORDER_CANCELLED_" + disposition.name());
				audit.success(AuditEventType.FINANCE_ALLOCATION_RELEASED, actor, details);
			}
			if (disposition == PaymentsDisposition.REFUND) {
				payments.recordRefund(actor, payment, released, payment.methodId(), null, reason);
			}
		}
	}
}
