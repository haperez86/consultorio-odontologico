package com.sonrisa.documents.templates;

import java.util.Map;
import java.util.UUID;

import com.sonrisa.documents.core.DocumentContent;

/**
 * What is persisted in {@code document_template_version.content}: the structured document plus the stored files of
 * its images. Immutable once the version row exists (database trigger).
 */
public record StoredTemplateContent(int schema, DocumentContent content, Map<String, StoredImage> images,
		boolean hasSessionControls) {

	public static final int CURRENT_SCHEMA = 1;

	public record StoredImage(UUID fileId, String contentType, String sha256) {
	}
}
