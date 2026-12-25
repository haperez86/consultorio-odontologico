package com.sonrisa.documents.issuance;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class SimulatedDeliveryTest {

	private final ApplicationContextRunner app = new ApplicationContextRunner().withUserConfiguration(SimulatedDelivery.class);

	@Test
	void isOffUnlessAskedForEvenInTheTestProfile() {
		app.run(c -> assertThat(c.getBean(SimulatedDelivery.class).enabled()).isFalse());
		app.withPropertyValues("spring.profiles.active=test").run(c -> assertThat(c.getBean(SimulatedDelivery.class).enabled()).isFalse());
	}

	@Test
	void canBeTurnedOnOnlyInTheTestProfile() {
		var on = app.withPropertyValues(SimulatedDelivery.PROPERTY + "=true");
		on.withPropertyValues("spring.profiles.active=test").run(c -> assertThat(c.getBean(SimulatedDelivery.class).enabled()).isTrue());
		on.run(c -> assertThat(c).hasFailed());
		on.withPropertyValues("spring.profiles.active=dev").run(c -> assertThat(c).hasFailed());
	}
}
