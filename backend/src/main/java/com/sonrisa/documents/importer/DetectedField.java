package com.sonrisa.documents.importer;

/** A field found by its printed label; {@code label} has no trailing colon, {@code position} is 0-based. */
public record DetectedField(String key, String label, int position) {
}
