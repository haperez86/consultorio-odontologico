package com.sonrisa.clinic.domain;

/** One opening range of a weekday (ISO, 1 = Monday), with local times as {@code HH:mm}. */
public record OpeningRange(int weekday, String opensAt, String closesAt) {
}
