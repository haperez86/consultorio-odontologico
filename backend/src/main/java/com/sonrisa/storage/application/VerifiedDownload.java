package com.sonrisa.storage.application;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.function.Consumer;

import com.sonrisa.storage.domain.StoredFile;

/**
 * A stored file that already passed the size and SHA-256 check (first pass) and is positioned to be streamed
 * (second pass) over the same open channel. Nothing larger than {@link #BUFFER_SIZE} is ever held in memory.
 *
 * <p>The second pass recomputes the hash while sending and withholds the final chunk until the digest is
 * confirmed, so a file altered between the passes ends with a connection that is short of its
 * {@code Content-Length} instead of a seemingly complete download. Must be closed.
 */
public final class VerifiedDownload implements Closeable {

	static final int BUFFER_SIZE = 64 * 1024;

	private final StoredFile metadata;
	private final SeekableByteChannel channel;
	private final Runnable onCompleted;
	private final Consumer<String> onFailed;
	private boolean used;

	VerifiedDownload(StoredFile metadata, SeekableByteChannel channel, Runnable onCompleted,
			Consumer<String> onFailed) {
		this.metadata = metadata;
		this.channel = channel;
		this.onCompleted = onCompleted;
		this.onFailed = onFailed;
	}

	public StoredFile metadata() {
		return metadata;
	}

	/**
	 * Streams the verified bytes. Throws {@link IOException} (after auditing the failure) when the bytes no
	 * longer match what was verified; a write failure (e.g. the client left) is propagated untouched.
	 */
	public void writeTo(OutputStream out) throws IOException {
		if (used) {
			throw new IllegalStateException("A download can only be streamed once");
		}
		used = true;
		channel.position(0);
		MessageDigest digest = newDigest();
		byte[] current = new byte[BUFFER_SIZE];
		byte[] pending = new byte[BUFFER_SIZE];
		int pendingLength = 0;
		long total = 0;
		while (true) {
			int read = fill(channel, current);
			if (read <= 0) {
				break;
			}
			total += read;
			if (total > metadata.sizeBytes()) {
				fail("HASH_MISMATCH");
			}
			digest.update(current, 0, read);
			if (pendingLength > 0) {
				out.write(pending, 0, pendingLength);
			}
			byte[] swap = pending;
			pending = current;
			current = swap;
			pendingLength = read;
		}
		if (total != metadata.sizeBytes() || !matches(digest, metadata.sha256())) {
			fail("HASH_MISMATCH");
		}
		onCompleted.run();
		if (pendingLength > 0) {
			out.write(pending, 0, pendingLength);
		}
		out.flush();
	}

	private void fail(String problem) throws IOException {
		onFailed.accept(problem);
		throw new IOException("Integrity check failed while streaming the file");
	}

	@Override
	public void close() throws IOException {
		channel.close();
	}

	/** First pass: returns {@code null} when size and SHA-256 match, otherwise the problem code. */
	static String check(SeekableByteChannel channel, StoredFile file) throws IOException {
		MessageDigest digest = newDigest();
		byte[] buffer = new byte[BUFFER_SIZE];
		long total = 0;
		int read;
		while ((read = fill(channel, buffer)) > 0) {
			total += read;
			if (total > file.sizeBytes()) {
				return "HASH_MISMATCH"; // stop early: never read an unbounded file
			}
			digest.update(buffer, 0, read);
		}
		return total == file.sizeBytes() && matches(digest, file.sha256()) ? null : "HASH_MISMATCH";
	}

	/** Reads until the buffer is full or the channel ends; returns the bytes read (0 at the end). */
	private static int fill(SeekableByteChannel channel, byte[] target) throws IOException {
		ByteBuffer buffer = ByteBuffer.wrap(target);
		while (buffer.hasRemaining()) {
			if (channel.read(buffer) < 0) {
				break;
			}
		}
		return buffer.position();
	}

	private static boolean matches(MessageDigest digest, String expectedHex) {
		String actual = HexFormat.of().formatHex(digest.digest());
		return MessageDigest.isEqual(actual.getBytes(StandardCharsets.US_ASCII),
				expectedHex.getBytes(StandardCharsets.US_ASCII));
	}

	private static MessageDigest newDigest() {
		try {
			return MessageDigest.getInstance("SHA-256");
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}
}
