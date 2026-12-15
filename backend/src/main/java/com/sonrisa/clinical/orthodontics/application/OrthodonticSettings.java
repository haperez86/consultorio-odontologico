package com.sonrisa.clinical.orthodontics.application;

import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.sonrisa.clinical.orthodontics.domain.OrthodonticViews.Config;

/**
 * Configurable rules of the orthodontic values. Every one of them is a question still pending clinical ratification
 * (DP-04 Q4, Q13, Q14): the defaults decide nothing clinical.
 */
@Component
public class OrthodonticSettings {

	private final List<String> classOptions;
	private final List<String> scopeOptions;
	private final int minJustificationChars;
	private final int minPrintedChars;
	private final int printedMaxChars;

	OrthodonticSettings(@Value("${sonrisa.orthodontics.class-options:}") String classOptions,
			@Value("${sonrisa.orthodontics.scope-options:}") String scopeOptions,
			@Value("${sonrisa.orthodontics.min-justification-chars:1}") int minJustificationChars,
			@Value("${sonrisa.orthodontics.min-printed-chars:1}") int minPrintedChars,
			@Value("${sonrisa.orthodontics.printed-max-chars:60}") int printedMaxChars) {
		this.classOptions = split(classOptions);
		this.scopeOptions = split(scopeOptions);
		this.minJustificationChars = Math.max(1, minJustificationChars);
		this.minPrintedChars = Math.max(1, minPrintedChars);
		this.printedMaxChars = Math.max(this.minPrintedChars, printedMaxChars);
	}

	private static List<String> split(String raw) {
		if (raw == null || raw.isBlank()) {
			return List.of();
		}
		return Arrays.stream(raw.split(",")).map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
	}

	/** Empty = free text. */
	public List<String> classOptions() {
		return classOptions;
	}

	/** Empty = the generalized scope is not offered. */
	public List<String> scopeOptions() {
		return scopeOptions;
	}

	public int minJustificationChars() {
		return minJustificationChars;
	}

	public int minPrintedChars() {
		return minPrintedChars;
	}

	public int printedMaxChars() {
		return printedMaxChars;
	}

	public Config view() {
		return new Config(classOptions.isEmpty() ? null : classOptions, scopeOptions, minJustificationChars, minPrintedChars,
				printedMaxChars);
	}
}
