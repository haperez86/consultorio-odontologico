package com.sonrisa.messaging.domain;

import java.time.Instant;

/** Connection data. Holds no secret: the access token lives only in the server environment. */
public record WhatsAppConnection(ProviderKind provider, String status, String displayPhone, String displayName,
		String wabaId, String phoneNumberId, String qualityRating, Instant lastCheckedAt) {
}
