package com.sonrisa.finance.orders.domain;

import java.util.Optional;

/** What happens with the payments applied to an order that is cancelled (RF-096). */
public enum PaymentsDisposition {
	/** The allocations are released to credit in favour of the patient. */
	CREDIT,
	/** The allocations are released and a refund is registered. */
	REFUND,
	/** The allocations stay on the cancelled order, with the reason of the cancellation. */
	RETAIN;

	public static Optional<PaymentsDisposition> parse(String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		try {
			return Optional.of(valueOf(raw.strip()));
		}
		catch (IllegalArgumentException ex) {
			return Optional.empty();
		}
	}
}
