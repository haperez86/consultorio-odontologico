package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.sonrisa.finance.shared.FinanceException;
import com.sonrisa.finance.shared.FinanceMoney;
import com.sonrisa.finance.shared.FinanceSettings;

/** Money is an exact decimal string (S5, RF-135). The defaults are the ones of application.properties. */
class FinanceMoneyTest extends FinanceTestSupport {

	@Autowired
	private FinanceMoney money;
	@Autowired
	private FinanceSettings settings;

	@Test
	void settingsCarryTheDocumentedDefaults() {
		assertThat(settings.currency()).isEqualTo("COP");
		assertThat(settings.amountScale()).isEqualTo(2);
		assertThat(settings.allowCredit()).isFalse();
		assertThat(settings.duplicateWindowMinutes()).isEqualTo(10);
		assertThat(settings.deliveryWithBalance()).isEqualTo(FinanceSettings.DeliveryWithBalance.WARN);
	}

	@Test
	void parsesExactDecimalsAndFormatsThemCanonically() {
		assertThat(money.parsePositive("700000", "v")).isEqualByComparingTo("700000");
		assertThat(money.format(money.parsePositive("700000.00", "v"))).isEqualTo("700000");
		assertThat(money.format(money.parsePositive("1250.5", "v"))).isEqualTo("1250.50");
		assertThat(money.format(new BigDecimal("0.10").add(new BigDecimal("0.20")))).isEqualTo("0.30");
		assertThat(money.format(null)).isNull();
		assertThat(money.parseNonNegative("0", "v")).isEqualByComparingTo("0");
	}

	@Test
	void rejectsAnythingThatIsNotAPositiveDecimalWithinTheScale() {
		for (String bad : new String[] { null, "", " ", "-1", "+1", "0", "0.00", "1.234", "1e3", "NaN", "1,5", "12345678901234" }) {
			assertThatThrownBy(() -> money.parsePositive(bad, "El valor")).as(String.valueOf(bad)).isInstanceOf(FinanceException.class);
		}
	}

	@Test
	void aConfiguredScaleAboveTwoIsClampedToTheColumnScaleSoMoneyCanNeverOverflowNumeric142() throws Exception {
		var constructor = FinanceSettings.class.getDeclaredConstructors()[0];
		constructor.setAccessible(true);
		for (int configured : new int[] { 3, 4, 10, 99 }) {
			FinanceSettings clamped = (FinanceSettings) constructor.newInstance("COP", configured, false, 10, "WARN");
			assertThat(clamped.amountScale()).as("configured %s", configured).isEqualTo(2);
		}
		FinanceSettings negative = (FinanceSettings) constructor.newInstance("COP", -3, false, 10, "WARN");
		assertThat(negative.amountScale()).isZero();
		assertThatThrownBy(() -> money.parsePositive("1.005", "El valor")).isInstanceOf(FinanceException.class)
				.hasMessageContaining("decimales");
	}
}
