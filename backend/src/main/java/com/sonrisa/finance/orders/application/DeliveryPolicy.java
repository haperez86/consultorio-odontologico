package com.sonrisa.finance.orders.application;

import java.math.BigDecimal;

import org.springframework.http.HttpStatus;

import com.sonrisa.finance.shared.FinanceException;
import com.sonrisa.finance.shared.FinanceSettings.DeliveryWithBalance;

/** Delivery with an outstanding balance (RF-097, P-26): warn (needs an explicit confirmation) or block, by configuration. */
final class DeliveryPolicy {

	static final String CODE = "BALANCE_PENDING";

	private DeliveryPolicy() {
	}

	/** Throws 422 {@code BALANCE_PENDING} when the order cannot be delivered as requested. */
	static void check(DeliveryWithBalance mode, BigDecimal outstanding, boolean confirmed, String formattedOutstanding) {
		if (outstanding.signum() <= 0) {
			return;
		}
		if (mode == DeliveryWithBalance.BLOCK) {
			throw new FinanceException(HttpStatus.UNPROCESSABLE_ENTITY, CODE, "La orden tiene un saldo pendiente de "
					+ formattedOutstanding + " y la política del consultorio no permite entregarla con saldo.");
		}
		if (!confirmed) {
			throw new FinanceException(HttpStatus.UNPROCESSABLE_ENTITY, CODE, "La orden tiene un saldo pendiente de "
					+ formattedOutstanding + ". Confirme la entrega con saldo para continuar.");
		}
	}
}
