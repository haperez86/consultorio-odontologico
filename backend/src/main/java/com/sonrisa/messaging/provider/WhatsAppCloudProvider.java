package com.sonrisa.messaging.provider;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.sonrisa.messaging.domain.ProviderKind;
import com.sonrisa.messaging.port.MessagingProvider;
import com.sonrisa.messaging.port.OutboundRequest;
import com.sonrisa.messaging.port.SendResult;

/**
 * Structure for Meta WhatsApp Cloud API. PHASE 1: NOT ENABLED. {@link #ready()} is always false and {@link #send} never
 * calls any network. The real adapter (Graph API call, error mapping, token from {@code sonrisa.messaging.whatsapp.access-token})
 * is a later phase and depends on the clinic's Meta account.
 */
@Component
public class WhatsAppCloudProvider implements MessagingProvider {

	private final boolean tokenConfigured;

	WhatsAppCloudProvider(@Value("${sonrisa.messaging.whatsapp.access-token:}") String accessToken) {
		// Only presence is kept for the status screen; the value is never stored, returned or logged.
		this.tokenConfigured = accessToken != null && !accessToken.isBlank();
	}

	public boolean tokenConfigured() {
		return tokenConfigured;
	}

	@Override
	public ProviderKind kind() {
		return ProviderKind.WHATSAPP_CLOUD;
	}

	@Override
	public boolean ready() {
		return false;
	}

	@Override
	public String notReadyReason() {
		return "El envío real por WhatsApp Cloud API no está habilitado en esta fase.";
	}

	@Override
	public SendResult send(OutboundRequest request) {
		throw new IllegalStateException("WhatsAppCloudProvider is not enabled in phase 1");
	}
}
