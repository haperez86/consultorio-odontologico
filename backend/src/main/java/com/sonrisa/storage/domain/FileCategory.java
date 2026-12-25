package com.sonrisa.storage.domain;

/** Coarse classification of a stored file. Categories carry no content and no clinical meaning. */
public enum FileCategory {
	GENERAL,
	/** Patient documents and signature images: only the documents module serves them, after its own authorization. */
	DOCUMENT,
	CONSENT_TEMPLATE;

	/** Whether {@code file:read} alone is enough to read it by id. A new category must be classified here to compile. */
	public boolean readableById() {
		return switch (this) {
			case GENERAL, CONSENT_TEMPLATE -> true;
			case DOCUMENT -> false;
		};
	}
}
