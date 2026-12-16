package com.sonrisa.finance.shared;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Read of the administrable payment methods (V23) for the expenses and the lab payments, which are paid by the same methods. */
@Component
public class PaymentMethodLookup {

	public record Method(UUID id, String label, boolean active, boolean requiresReference) {
	}

	private final JdbcClient jdbc;

	PaymentMethodLookup(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<Method> find(UUID id) {
		return jdbc.sql("SELECT id, label, active, requires_reference FROM payment_method WHERE id = :id").param("id", id)
				.query((rs, n) -> new Method(rs.getObject("id", UUID.class), rs.getString("label"), rs.getBoolean("active"),
						rs.getBoolean("requires_reference")))
				.optional();
	}

	/** The method, which must exist and be active (422 otherwise). */
	public Method active(UUID id) {
		if (id == null) {
			throw FinanceException.invalid("El medio de pago es obligatorio.");
		}
		Method method = find(id).orElseThrow(() -> FinanceException.invalid("El medio de pago no existe."));
		if (!method.active()) {
			throw FinanceException.invalid("El medio de pago está inactivo.");
		}
		return method;
	}

	/** The normalized reference, required when the method demands one. */
	public static String reference(Method method, String raw) {
		String reference = FinanceText.optional(raw, 80, "La referencia");
		if (method.requiresReference() && reference == null) {
			throw FinanceException.invalid("El medio de pago «" + method.label() + "» exige una referencia.");
		}
		return reference;
	}
}
