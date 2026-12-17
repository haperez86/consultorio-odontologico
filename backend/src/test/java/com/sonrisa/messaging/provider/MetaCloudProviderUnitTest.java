package com.sonrisa.messaging.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import com.sonrisa.messaging.domain.ProviderKind;
import com.sonrisa.messaging.domain.WhatsAppConnection;
import com.sonrisa.messaging.persistence.MessagingRepository;
import com.sonrisa.messaging.port.OutboundRequest;
import com.sonrisa.messaging.port.SendResult;

/** Gating and error mapping of the Meta provider. No network: a connection to a closed port is the only call made. */
class MetaCloudProviderUnitTest {

	private static MetaCloudConfig config(boolean enabled, String token, String phoneId, String allowed, boolean any, String url) {
		return new MetaCloudConfig(enabled, "v24.0", url, Duration.ofSeconds(1), Duration.ofSeconds(1), phoneId, "", token, "", "",
				allowed, any, "BAJA,STOP", false);
	}

	private static WhatsAppCloudProvider provider(MetaCloudConfig c, String storedPhoneId, String url) {
		MessagingRepository repo = mock(MessagingRepository.class);
		when(repo.connection()).thenReturn(new WhatsAppConnection(ProviderKind.WHATSAPP_CLOUD, "PENDING", null, null, null, storedPhoneId, null, null));
		return new WhatsAppCloudProvider(c, new MetaGraphClient(c, JsonMapper.builder().build()), repo);
	}

	private static OutboundRequest request() {
		Map<String, String> vars = new LinkedHashMap<>();
		vars.put("nombre", "Ana");
		return new OutboundRequest("K", "cita_confirmacion", "es", vars, "+573000000000", "texto");
	}

	@Test
	void havingCredentialsAloneNeverMakesItReady() {
		var p = provider(config(false, "T", "123", "", true, "http://127.0.0.1:1"), null, null);
		assertThat(p.ready()).isFalse();
		assertThat(p.notReadyReason()).contains("real-send-enabled");
		assertThatThrownBy(() -> p.send(request())).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void missingTokenOrPhoneNumberIdKeepsItNotReady() {
		assertThat(provider(config(true, "", "123", "", true, "http://127.0.0.1:1"), null, null).ready()).isFalse();
		assertThat(provider(config(true, "T", "", "", true, "http://127.0.0.1:1"), null, null).ready()).isFalse();
		assertThat(provider(config(true, "T", "", "", true, "http://127.0.0.1:1"), "999", null).ready()).isTrue();
	}

	@Test
	void recipientsAreRestrictedToTheTestListUnlessTheClinicOpensSending() {
		var restricted = provider(config(true, "T", "1", "+57 300 000 0000", false, "http://x"), null, null);
		assertThat(restricted.recipientAllowed("+573000000000")).isTrue();
		assertThat(restricted.recipientAllowed("+573111111111")).isFalse();
		assertThat(provider(config(true, "T", "1", "", false, "http://x"), null, null).recipientAllowed("+573000000000")).isFalse();
		assertThat(provider(config(true, "T", "1", "", true, "http://x"), null, null).recipientAllowed("+573111111111")).isTrue();
	}

	@Test
	void aConnectionThatNeverOpenedIsRetryableAndNothingWasSent() {
		var p = provider(config(true, "TOKEN-SYNTH", "123", "", true, "http://127.0.0.1:1"), null, null);
		SendResult r = p.send(request());
		assertThat(r.accepted()).isFalse();
		assertThat(r.retryable()).isTrue();
		assertThat(r.errorCode()).isEqualTo("TRANSPORT_ERROR");
		assertThat(r.toString()).doesNotContain("TOKEN-SYNTH").doesNotContain("573000000000");
	}

	@Test
	void errorCodesAreClassified() {
		assertThat(MetaErrorClassifier.classify(401, 190).code()).isEqualTo("AUTH_INVALID");
		assertThat(MetaErrorClassifier.classify(403, 10).code()).isEqualTo("PERMISSION_DENIED");
		assertThat(MetaErrorClassifier.classify(403, 200).retryable()).isFalse();
		assertThat(MetaErrorClassifier.classify(400, 133010).code()).isEqualTo("NUMBER_NOT_REGISTERED");
		assertThat(MetaErrorClassifier.classify(400, 132001).code()).isEqualTo("TEMPLATE_NOT_APPROVED");
		assertThat(MetaErrorClassifier.classify(400, 132015).code()).isEqualTo("TEMPLATE_NOT_APPROVED");
		assertThat(MetaErrorClassifier.classify(400, 131026).code()).isEqualTo("RECIPIENT_INVALID");
		assertThat(MetaErrorClassifier.classify(400, 131030).code()).isEqualTo("RECIPIENT_INVALID");
		assertThat(MetaErrorClassifier.classify(429, 130429).retryable()).isTrue();
		assertThat(MetaErrorClassifier.classify(500, 131000).retryable()).isTrue();
		assertThat(MetaErrorClassifier.classify(503, -1).retryable()).isTrue();
		assertThat(MetaErrorClassifier.classify(400, 999999).retryable()).isFalse();
	}
}
