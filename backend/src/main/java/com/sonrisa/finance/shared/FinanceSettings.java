package com.sonrisa.finance.shared;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configurable rules of the finance module (RF-135 and the decisions still pending from the clinic: P-25..P-28). Every value
 * is a default that decides nothing on behalf of the clinic; see {@code sonrisa.finance.*} in application.properties.
 */
@Component
public class FinanceSettings {

	/** What happens when an order is delivered with an outstanding balance (P-26). */
	public enum DeliveryWithBalance { WARN, BLOCK }

	private final String currency;
	private final int amountScale;
	private final boolean allowCredit;
	private final int duplicateWindowMinutes;
	private final DeliveryWithBalance deliveryWithBalance;

	FinanceSettings(@Value("${sonrisa.finance.currency:COP}") String currency,
			@Value("${sonrisa.finance.amount-scale:2}") int amountScale,
			@Value("${sonrisa.finance.allow-credit:false}") boolean allowCredit,
			@Value("${sonrisa.finance.duplicate-window-minutes:10}") int duplicateWindowMinutes,
			@Value("${sonrisa.finance.delivery-with-balance:WARN}") String deliveryWithBalance) {
		this.currency = currency == null || currency.isBlank() ? "COP" : currency.strip().toUpperCase();
		// the columns are numeric(14,2): more than two decimals cannot be stored
		this.amountScale = Math.max(0, Math.min(2, amountScale));
		this.allowCredit = allowCredit;
		this.duplicateWindowMinutes = Math.max(0, duplicateWindowMinutes);
		this.deliveryWithBalance = "BLOCK".equalsIgnoreCase(deliveryWithBalance == null ? "" : deliveryWithBalance.strip())
				? DeliveryWithBalance.BLOCK : DeliveryWithBalance.WARN;
	}

	public String currency() {
		return currency;
	}

	/** Maximum number of decimals accepted in an amount (0 = whole units only). */
	public int amountScale() {
		return amountScale;
	}

	public boolean allowCredit() {
		return allowCredit;
	}

	public int duplicateWindowMinutes() {
		return duplicateWindowMinutes;
	}

	public DeliveryWithBalance deliveryWithBalance() {
		return deliveryWithBalance;
	}
}
