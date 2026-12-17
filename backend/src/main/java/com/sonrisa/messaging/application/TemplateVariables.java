package com.sonrisa.messaging.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recovers the values of a template's variables from the text that was rendered when the message was queued, so a template
 * message to Meta carries the very same values the clinic saw in the history. Parameters are returned in order of appearance
 * in the body: that is the order Meta's positional placeholders ({{1}}, {{2}}...) must follow when the template is created.
 */
final class TemplateVariables {

	private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([a-z_]+)}}");

	private TemplateVariables() {
	}

	/** Values by variable name, in body order; empty when the rendered text does not match the template body. */
	static Optional<Map<String, String>> extract(String bodyPreview, String renderedText) {
		if (bodyPreview == null || renderedText == null) {
			return Optional.empty();
		}
		List<String> names = new ArrayList<>();
		StringBuilder regex = new StringBuilder("^");
		Matcher m = PLACEHOLDER.matcher(bodyPreview);
		int last = 0;
		while (m.find()) {
			regex.append(Pattern.quote(bodyPreview.substring(last, m.start()))).append("(.*?)");
			names.add(m.group(1));
			last = m.end();
		}
		regex.append(Pattern.quote(bodyPreview.substring(last))).append("$");
		Matcher values = Pattern.compile(regex.toString(), Pattern.DOTALL).matcher(renderedText);
		if (!values.matches()) {
			return Optional.empty();
		}
		Map<String, String> out = new LinkedHashMap<>();
		for (int i = 0; i < names.size(); i++) {
			String value = values.group(i + 1);
			// Meta rejects empty parameters and newlines/tabs in a body parameter.
			if (value.isBlank() || value.contains("\n") || value.contains("\t")) {
				return Optional.empty();
			}
			out.putIfAbsent(names.get(i), value);
		}
		return Optional.of(out);
	}
}
