package com.sonrisa.storage.domain;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.SeekableByteChannel;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Where file bytes live. Implementations must keep them private (never reachable by a public URL) and
 * address them only by an internal random key, never by a user-supplied name.
 */
public interface StoragePort {

	/** Stores the bytes under {@code key} atomically: readers see either nothing or the complete content. */
	void write(UUID key, InputStream content) throws IOException;

	/** Opens the bytes; throws {@link java.nio.file.NoSuchFileException} when absent. */
	InputStream open(UUID key) throws IOException;

	/** Removes the bytes; absent keys are ignored. */
	void delete(UUID key) throws IOException;

	/**
	 * Opens the bytes as a repositionable read-only channel so one descriptor can be read twice (verify, then
	 * stream). Throws {@link java.nio.file.NoSuchFileException} when absent.
	 */
	SeekableByteChannel openChannel(UUID key) throws IOException;

	/** Size of the stored bytes, or empty when absent (or not a regular file). */
	Optional<Long> sizeOf(UUID key) throws IOException;

	/** Lists stored regular files (links, temporary and quarantined files are not listed). */
	List<StoredObject> list() throws IOException;

	/** Moves the bytes to quarantine keeping their name; never deletes. Returns false when nothing was moved. */
	boolean quarantine(UUID key) throws IOException;

	/** A file found on disk: its key, size and last modification time. */
	record StoredObject(UUID key, long sizeBytes, java.time.Instant lastModified) {
	}
}
