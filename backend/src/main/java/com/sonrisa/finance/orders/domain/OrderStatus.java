package com.sonrisa.finance.orders.domain;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * States of a work order and the transitions of table 13.3.1 of the specification (RF-092). The table is PROPOSED and pending
 * validation by the clinic (P-29); the database holds the same table ({@code work_order_transition_allowed}).
 */
public enum OrderStatus {
	CREADA, PENDIENTE_IMPRESION, IMPRESION_REALIZADA, EN_LABORATORIO, RECIBIDA_LABORATORIO, LISTA_PARA_ENTREGA, ENTREGADA, CANCELADA;

	public Set<OrderStatus> next() {
		return switch (this) {
			case CREADA -> EnumSet.of(PENDIENTE_IMPRESION, LISTA_PARA_ENTREGA, CANCELADA);
			case PENDIENTE_IMPRESION -> EnumSet.of(IMPRESION_REALIZADA, CANCELADA);
			case IMPRESION_REALIZADA -> EnumSet.of(EN_LABORATORIO, LISTA_PARA_ENTREGA, CANCELADA);
			case EN_LABORATORIO -> EnumSet.of(RECIBIDA_LABORATORIO, CANCELADA);
			case RECIBIDA_LABORATORIO -> EnumSet.of(LISTA_PARA_ENTREGA, EN_LABORATORIO, CANCELADA);
			case LISTA_PARA_ENTREGA -> EnumSet.of(ENTREGADA, CANCELADA);
			case ENTREGADA, CANCELADA -> EnumSet.noneOf(OrderStatus.class);
		};
	}

	public boolean allows(OrderStatus target) {
		return next().contains(target);
	}

	public boolean isFinal() {
		return this == ENTREGADA || this == CANCELADA;
	}

	public static Optional<OrderStatus> parse(String raw) {
		if (raw == null) {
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
