package com.sonrisa.messaging.domain;

import java.util.List;
import java.util.UUID;

public record MessageTemplate(UUID id, String code, MessageKind kind, String metaName, String language, String category,
		String approvalStatus, String bodyPreview, List<String> variables, boolean active, String qualityScore,
		boolean confirmationButtons) {
}
