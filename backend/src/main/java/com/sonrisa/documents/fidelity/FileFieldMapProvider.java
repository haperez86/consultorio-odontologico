package com.sonrisa.documents.fidelity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.sonrisa.documents.overlay.FieldMapConfig;

import tools.jackson.databind.json.JsonMapper;

/**
 * Reads {@code <template code>.fieldmap.json} from {@code sonrisa.documents.fidelity.fieldmaps-dir}. The directory is
 * private clinic configuration and is never part of the repository. Unset means no template uses the fidelity path.
 */
@Component
class FileFieldMapProvider implements FieldMapProvider {

	private static final Pattern SAFE_CODE = Pattern.compile("[A-Za-z0-9_-]{1,60}");

	private final Path dir;
	private final JsonMapper json;

	FileFieldMapProvider(@Value("${sonrisa.documents.fidelity.fieldmaps-dir:}") String dir, JsonMapper json) {
		this.dir = dir == null || dir.isBlank() ? null : Path.of(dir);
		this.json = json;
	}

	@Override
	public Optional<FieldMapConfig> forTemplate(String templateCode) {
		if (dir == null || templateCode == null || !SAFE_CODE.matcher(templateCode).matches()) {
			return Optional.empty();
		}
		Path file = dir.resolve(templateCode + ".fieldmap.json").normalize();
		if (!file.startsWith(dir.normalize()) || !Files.isRegularFile(file)) {
			return Optional.empty();
		}
		try {
			return Optional.of(json.readValue(Files.readString(file), FieldMapConfig.class));
		}
		catch (IOException | RuntimeException ex) {
			throw new IllegalStateException("The field map of template " + templateCode + " cannot be read.", ex);
		}
	}
}
