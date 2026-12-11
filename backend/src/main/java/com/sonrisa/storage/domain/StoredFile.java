package com.sonrisa.storage.domain;

import java.time.Instant;
import java.util.UUID;

/** Metadata of a privately stored file. {@code storageKey} is internal and never leaves the backend. */
public record StoredFile(
		UUID id,
		UUID storageKey,
		String originalName,
		String contentType,
		long sizeBytes,
		String sha256,
		FileCategory category,
		UUID uploadedBy,
		Instant createdAt,
		Instant deletedAt) {

	public boolean isDeleted() {
		return deletedAt != null;
	}
}
