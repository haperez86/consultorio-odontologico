package com.sonrisa.clinical.visual.domain;

import java.util.List;
import java.util.Map;

/** Current state of every tooth of a dentition. */
public record Odontogram(String dentition, List<Tooth> teeth) {

	/** {@code whole} is the whole-tooth finding; {@code surfaces} maps M|D|V|L|O to its current finding. */
	public record Tooth(int code, ToothFindingEntry whole, Map<String, ToothFindingEntry> surfaces) {
	}
}
