package com.sonrisa.finance.orders.application;

import java.math.BigDecimal;
import java.util.UUID;

import com.sonrisa.finance.orders.domain.PaymentsDisposition;
import com.sonrisa.identity.domain.SonrisaUserDetails;

/**
 * Integration point between the work orders (F1) and the payments (F2). Orders never read payment tables: the payments module
 * provides ONE bean implementing this interface and {@link OrderService} uses it when present. Until then no payment exists and
 * {@link #NONE} applies (nothing applied, nothing to dispose of).
 *
 * <p>Contract for the implementation: both methods run inside the transaction of the order operation, with the order row already
 * locked ({@code SELECT ... FOR UPDATE}); {@code appliedAmount} is the sum of the CURRENT allocations of the order (not released and
 * of a payment not reversed); {@code dispose} applies the {@link PaymentsDisposition} to those allocations, creating the releases
 * (CREDIT), the releases plus the refunds with their cash movements (REFUND), or leaving them untouched (RETAIN).
 */
public interface OrderPaymentsPort {

	OrderPaymentsPort NONE = new OrderPaymentsPort() {
		@Override
		public BigDecimal appliedAmount(UUID orderId) {
			return BigDecimal.ZERO;
		}

		@Override
		public void dispose(UUID orderId, PaymentsDisposition disposition, String reason, SonrisaUserDetails actor) {
			throw new IllegalStateException("There are no payments to dispose of");
		}
	};

	BigDecimal appliedAmount(UUID orderId);

	void dispose(UUID orderId, PaymentsDisposition disposition, String reason, SonrisaUserDetails actor);
}
