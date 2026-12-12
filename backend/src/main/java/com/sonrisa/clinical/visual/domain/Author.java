package com.sonrisa.clinical.visual.domain;

import java.util.UUID;

/** Who wrote a clinical entry. */
public record Author(UUID id, String displayName) {
}
