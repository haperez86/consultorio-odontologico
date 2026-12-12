package com.sonrisa.documents.importer;

import com.sonrisa.documents.core.DocumentContent.SignerRole;

/** A signing place as printed. The importer never decides whether the signer is required. */
public record DetectedSigner(SignerRole role, String label, boolean mentionsOptional) {
}
