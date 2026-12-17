package com.sonrisa.messaging.provider;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.sonrisa.messaging.domain.ProviderKind;
import com.sonrisa.messaging.persistence.MessagingRepository;
import com.sonrisa.messaging.port.MessagingProvider;
import com.sonrisa.messaging.port.OutboundRequest;
import com.sonrisa.messaging.port.SendResult;

/**
 * Meta WhatsApp Cloud API adapter. It is {@link #ready()} only when real sending was deliberately enabled
 * ({@code sonrisa.messaging.whatsapp.real-send-enabled}) AND the credentials and the business phone number id exist: selecting
 * this provider or having a token is never enough. {@link #send} then calls Meta through {@link MetaGraphClient}.
 */
@Component
public class WhatsAppCloudProvider implements MessagingProvider {

	private final MetaCloudConfig config;
	private final MetaGraphClient client;
	private final MessagingRepository repository;

	WhatsAppCloudProvider(MetaCloudConfig config, MetaGraphClient client, MessagingRepository repository) {
		this.config = config;
		this.client = client;
		this.repository = repository;
	}

	public boolean tokenConfigured() {
		return config.hasToken();
	}

	/** Phone number id from the connection screen, or the environment when the screen has none. */
	public String phoneNumberId() {
		String stored = repository.connection().phoneNumberId();
		return stored != null && !stored.isBlank() ? stored : config.envPhoneNumberId();
	}

	@Override
	public ProviderKind kind() {
		return ProviderKind.WHATSAPP_CLOUD;
	}

	@Override
	public boolean ready() {
		return notReadyReason() == null;
	}

	@Override
	public String notReadyReason() {
		if (!config.realSendEnabled()) {
			return "El envío real por WhatsApp no está habilitado (sonrisa.messaging.whatsapp.real-send-enabled).";
		}
		if (!config.hasToken()) {
			return "Falta el token de acceso de Meta en el servidor.";
		}
		if (phoneNumberId().isBlank()) {
			return "Falta el identificador del número empresarial (Phone Number ID).";
		}
		return null;
	}

	@Override
	public boolean recipientAllowed(String toE164) {
		return config.recipientAllowed(toE164);
	}

	@Override
	public SendResult send(OutboundRequest request) {
		if (!ready()) {
			// Defensive: the dispatcher already checks, but this class must never call the network when not ready.
			throw new IllegalStateException("WhatsAppCloudProvider is not ready");
		}
		List<String> ordered = new ArrayList<>();
		request.variables().values().forEach(ordered::add);
		return client.sendTemplate(phoneNumberId(), request, ordered);
	}
}
