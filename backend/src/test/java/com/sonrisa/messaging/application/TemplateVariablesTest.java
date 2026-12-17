package com.sonrisa.messaging.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class TemplateVariablesTest {

	private static final String BODY = "Hola {{nombre}}, su cita en {{consultorio}} quedó programada para el {{fecha}} a las {{hora}}.";

	@Test
	void valuesComeBackInOrderOfAppearanceInTheBody() {
		var v = TemplateVariables.extract(BODY, "Hola Ana, su cita en Salud & Estética Dental quedó programada para el 01/02/2041 a las 09:30.");
		assertThat(v).isPresent();
		assertThat(List.copyOf(v.get().keySet())).containsExactly("nombre", "consultorio", "fecha", "hora");
		assertThat(v.get().get("consultorio")).isEqualTo("Salud & Estética Dental");
		assertThat(v.get().get("hora")).isEqualTo("09:30");
	}

	@Test
	void aTextThatDoesNotMatchTheTemplateOrHasEmptyValuesIsRefused() {
		assertThat(TemplateVariables.extract(BODY, "otro texto")).isEmpty();
		assertThat(TemplateVariables.extract(BODY, "Hola , su cita en X quedó programada para el 1 a las 2.")).isEmpty();
		assertThat(TemplateVariables.extract(BODY, null)).isEmpty();
	}

	@Test
	void stopWordsAreNormalised() {
		assertThat(WhatsAppWebhookService.normalize("  Bája. ")).isEqualTo("BAJA");
		assertThat(WhatsAppWebhookService.normalize("¡stop!")).isEqualTo("STOP");
		assertThat(WhatsAppWebhookService.normalize("no quiero baja")).isEqualTo("NO QUIERO BAJA");
	}
}
