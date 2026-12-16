package com.sonrisa.finance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;

import com.sonrisa.finance.orders.application.OrderPaymentsPort;
import com.sonrisa.finance.orders.application.OrderService;
import com.sonrisa.finance.orders.domain.PaymentsDisposition;
import com.sonrisa.identity.domain.SonrisaUserDetails;

import tools.jackson.databind.JsonNode;

/**
 * The cancellation rules that depend on applied payments (RF-096) through the {@link OrderPaymentsPort} integration point.
 * The payments module (F2) does not exist yet, so a fake port stands in for it; no payment table is invented. The fake is installed
 * on the target of the service bean and always removed, so the shared application context stays untouched.
 */
class OrderCancellationWithPaymentsTest extends FinanceTestSupport {

	@Autowired
	private OrderService orderService;

	private Object target;
	private Object original;

	private static final class FakePort implements OrderPaymentsPort {
		BigDecimal applied;
		final List<PaymentsDisposition> disposed = new ArrayList<>();

		FakePort(String applied) {
			this.applied = new BigDecimal(applied);
		}

		@Override
		public BigDecimal appliedAmount(UUID orderId) {
			return applied;
		}

		@Override
		public void dispose(UUID orderId, PaymentsDisposition disposition, String reason, SonrisaUserDetails actor) {
			disposed.add(disposition);
			if (disposition != PaymentsDisposition.RETAIN) {
				applied = BigDecimal.ZERO;
			}
		}
	}

	@BeforeEach
	void swapPort() {
		target = AopTestUtils.getUltimateTargetObject(orderService);
		original = ReflectionTestUtils.getField(target, "paymentsPort");
	}

	@AfterEach
	void restorePort() {
		ReflectionTestUtils.setField(target, "paymentsPort", original);
	}

	private void install(FakePort port) {
		StaticListableBeanFactory factory = new StaticListableBeanFactory(Map.of("fakePort", port));
		ReflectionTestUtils.setField(target, "paymentsPort", factory.getBeanProvider(OrderPaymentsPort.class));
	}

	@Test
	void cancellingAnOrderWithAppliedPaymentsForcesADispositionAndNeverDropsThem() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = serviceWithTariff(dentist, "300000");
		String id = createOrder(dentist, patient(), service, "300000").get("id").asString();
		FakePort port = new FakePort("100000");
		install(port);
		String url = "/api/finance/orders/" + id + "/cancel";
		dentist.client().post(url, "{\"reason\":\"Cambio de plan\"}").andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("PAYMENTS_DISPOSITION_REQUIRED"));
		assertThat(port.disposed).isEmpty();
		assertThat(count("SELECT count(*) FROM audit_event WHERE event_type = 'FINANCE_ORDER_CANCELLED' AND outcome = 'FAILURE' AND actor_email = '"
				+ dentist.email() + "'")).isEqualTo(1);
		dentist.client().post(url, "{\"reason\":\"Cambio de plan\",\"paymentsDisposition\":\"REFUND\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELADA"));
		assertThat(port.disposed).containsExactly(PaymentsDisposition.REFUND);
		JsonNode order = json(dentist.client().get("/api/finance/orders/" + id));
		assertThat(order.get("events").get(order.get("events").size() - 1).get("disposition").asString()).isEqualTo("REFUND");
		assertThat(jdbc.sql("SELECT details->>'paymentsDisposition' FROM audit_event WHERE event_type = 'FINANCE_ORDER_CANCELLED' AND outcome = 'SUCCESS' AND actor_email = :e")
				.param("e", dentist.email()).query(String.class).single()).isEqualTo("REFUND");
	}

	@Test
	void anAdjustmentCannotLeaveTheValueBelowTheAppliedPaymentsAndDeliveryUsesTheOutstanding() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = serviceWithTariff(dentist, "300000");
		String id = createOrder(dentist, patient(), service, "300000").get("id").asString();
		install(new FakePort("300000"));
		dentist.client().post("/api/finance/orders/" + id + "/adjustments", "{\"kind\":\"DECREASE\",\"amount\":\"1\",\"reason\":\"Rebaja\"}")
				.andExpect(status().isUnprocessableEntity());
		JsonNode order = json(dentist.client().get("/api/finance/orders/" + id));
		assertThat(order.get("appliedAmount").asString()).isEqualTo("300000");
		assertThat(order.get("outstandingAmount").asString()).isEqualTo("0");
		// fully paid: the delivery needs no confirmation
		transition(dentist, id, "LISTA_PARA_ENTREGA").andExpect(status().isOk());
		dentist.client().post("/api/finance/orders/" + id + "/transition", "{\"toStatus\":\"ENTREGADA\",\"receivedByName\":\"Paciente Sintetico\"}")
				.andExpect(status().isOk());
	}

	@Test
	void retainingKeepsThePaymentsAndTheDispositionIsNotNeededWithoutThem() throws Exception {
		Actor dentist = actor("DENTIST");
		UUID service = serviceWithTariff(dentist, "300000");
		FakePort port = new FakePort("50000");
		install(port);
		String retained = createOrder(dentist, patient(), service, "300000").get("id").asString();
		dentist.client().post("/api/finance/orders/" + retained + "/cancel", "{\"reason\":\"Se conserva\",\"paymentsDisposition\":\"RETAIN\"}")
				.andExpect(status().isOk());
		assertThat(port.disposed).containsExactly(PaymentsDisposition.RETAIN);
		assertThat(port.applied).isEqualByComparingTo("50000");
		port.applied = BigDecimal.ZERO;
		String free = createOrder(dentist, patient(), service, "300000").get("id").asString();
		dentist.client().post("/api/finance/orders/" + free + "/cancel", "{\"reason\":\"Sin pagos\"}").andExpect(status().isOk());
		assertThat(port.disposed).hasSize(1);
	}
}
