package com.sonrisa.finance.orders.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

import com.sonrisa.finance.shared.FinanceException;
import com.sonrisa.finance.shared.FinanceSettings.DeliveryWithBalance;

/** P-26: delivery with an outstanding balance is a warning (needs confirmation) or a block, by configuration. No Spring context. */
class DeliveryPolicyTest {

	@Test
	void noBalanceAlwaysDelivers() {
		for (DeliveryWithBalance mode : DeliveryWithBalance.values()) {
			assertThatCode(() -> DeliveryPolicy.check(mode, BigDecimal.ZERO, false, "0")).doesNotThrowAnyException();
		}
	}

	@Test
	void warnNeedsConfirmationAndBlockNeverAllowsIt() {
		BigDecimal balance = new BigDecimal("125.00");
		assertThatThrownBy(() -> DeliveryPolicy.check(DeliveryWithBalance.WARN, balance, false, "125"))
				.isInstanceOfSatisfying(FinanceException.class, ex -> assertThat(ex.code()).isEqualTo("BALANCE_PENDING"));
		assertThatCode(() -> DeliveryPolicy.check(DeliveryWithBalance.WARN, balance, true, "125")).doesNotThrowAnyException();
		assertThatThrownBy(() -> DeliveryPolicy.check(DeliveryWithBalance.BLOCK, balance, true, "125"))
				.isInstanceOfSatisfying(FinanceException.class, ex -> assertThat(ex.status().value()).isEqualTo(422));
	}
}
