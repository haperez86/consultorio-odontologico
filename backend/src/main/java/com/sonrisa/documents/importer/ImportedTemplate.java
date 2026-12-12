package com.sonrisa.documents.importer;

import com.sonrisa.documents.core.DocumentContent;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record ImportedTemplate(DocumentContent content, Map<String, ImportedImage> images,
		List<DetectedField> fields, List<DetectedSigner> signers, boolean hasSessionControls,
		List<String> warnings) {

	public ImportedTemplate {
		images = Collections.unmodifiableMap(new LinkedHashMap<>(images));
		fields = List.copyOf(fields);
		signers = List.copyOf(signers);
		warnings = List.copyOf(warnings);
	}
}
