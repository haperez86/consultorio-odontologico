package com.sonrisa.finance.shared;

import java.math.BigDecimal;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Money is an exact decimal, never a float: it is read from a JSON string, validated (positive, at most
 * {@code amount-scale} decimals, at most 12 integer digits) and written back as a plain decimal string
 * ("700000", "1250.50"). Currency is configuration ({@link FinanceSettings}).
 */
@Component
public class FinanceMoney {

	private static final Pattern FORMAT = Pattern.compile("^\\d{1,12}(\\.\\d+)?$");

	private final FinanceSettings settings;

	FinanceMoney(FinanceSettings settings) {
		this.settings = settings;
	}

	/** A strictly positive amount, or 422. */
	public BigDecimal parsePositive(String raw, String field) {
		BigDecimal value = parse(raw, field);
		if (value.signum() <= 0) {
			throw FinanceException.invalid(field + " debe ser mayor que cero.");
		}
		return value;
	}

	/** A non-negative amount (zero allowed), or 422. */
	public BigDecimal parseNonNegative(String raw, String field) {
		return parse(raw, field);
	}

	private BigDecimal parse(String raw, String field) {
		String text = raw == null ? "" : raw.strip();
		if (!FORMAT.matcher(text).matches()) {
			throw FinanceException.invalid(field + " debe ser un monto decimal positivo, por ejemplo \"700000\" o \"1250.50\".");
		}
		BigDecimal value = new BigDecimal(text);
		if (value.stripTrailingZeros().scale() > settings.amountScale()) {
			throw FinanceException.invalid(field + " admite hasta " + settings.amountScale()
					+ (settings.amountScale() == 1 ? " decimal." : " decimales."));
		}
		return value.setScale(2, java.math.RoundingMode.UNNECESSARY);
	}

	/** Canonical JSON form: whole amounts without decimals, others with the minimum of two. */
	public String format(BigDecimal value) {
		if (value == null) {
			return null;
		}
		BigDecimal stripped = value.stripTrailingZeros();
		if (stripped.scale() <= 0) {
			return stripped.setScale(0).toPlainString();
		}
		return stripped.setScale(Math.max(stripped.scale(), Math.min(2, settings.amountScale()))).toPlainString();
	}
}
