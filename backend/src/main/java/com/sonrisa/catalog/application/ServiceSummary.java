package com.sonrisa.catalog.application;

import java.util.UUID;

/** Minimal view of a service for other modules (never carries prices). */
public record ServiceSummary(UUID id, String name, Integer suggestedDurationMinutes, boolean active) {
}
