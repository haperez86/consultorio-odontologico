package com.sonrisa.documents.importer;

import java.util.Arrays;
import java.util.Objects;

/** A PNG or JPEG extracted from the DOCX; {@code ref} is {@code "img-"} plus the first 12 hex chars of the hash. */
public record ImportedImage(String ref, String contentType, byte[] bytes, String sha256) {

	@Override
	public boolean equals(Object o) {
		return o instanceof ImportedImage other && ref.equals(other.ref) && contentType.equals(other.contentType)
				&& sha256.equals(other.sha256) && Arrays.equals(bytes, other.bytes);
	}

	@Override
	public int hashCode() {
		return Objects.hash(ref, contentType, sha256);
	}

	@Override
	public String toString() {
		return "ImportedImage[ref=" + ref + ", contentType=" + contentType + ", size=" + bytes.length + "]";
	}
}
