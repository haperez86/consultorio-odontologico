package com.sonrisa.documents.importer;

import java.util.Optional;

/** Supplied by the caller: canonical field key for a label printed in a template, if it is known. */
@FunctionalInterface
public interface FieldKeyResolver {

	Optional<String> resolve(String label);
}
