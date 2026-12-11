package com.sonrisa.storage.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.sonrisa.storage.domain.FileCategory;
import com.sonrisa.storage.domain.StoredFile;

/** Streaming checks without any full in-memory copy: the content is generated on the fly. */
class VerifiedDownloadTest {

	private static final long TEN_MB = 10L * 1024 * 1024;

	/** Deterministic content derived from the position; never materialized as one array. */
	private static final class PatternChannel implements SeekableByteChannel {

		private final long size;
		private long position;
		private long flipAt = -1;
		int maxRead;
		boolean closed;

		PatternChannel(long size) {
			this.size = size;
		}

		static byte at(long position) {
			return (byte) (position * 31 + (position >> 8));
		}

		@Override
		public int read(ByteBuffer dst) {
			if (position >= size) {
				return -1;
			}
			int n = (int) Math.min(dst.remaining(), size - position);
			maxRead = Math.max(maxRead, n);
			for (int i = 0; i < n; i++) {
				long p = position + i;
				dst.put(p == flipAt ? (byte) (at(p) ^ 1) : at(p));
			}
			position += n;
			return n;
		}

		@Override
		public SeekableByteChannel position(long newPosition) {
			position = newPosition;
			return this;
		}

		@Override
		public long position() {
			return position;
		}

		@Override
		public long size() {
			return size;
		}

		@Override
		public int write(ByteBuffer src) {
			throw new UnsupportedOperationException();
		}

		@Override
		public SeekableByteChannel truncate(long size) {
			throw new UnsupportedOperationException();
		}

		@Override
		public boolean isOpen() {
			return !closed;
		}

		@Override
		public void close() {
			closed = true;
		}
	}

	private static String hashOf(long size) throws Exception {
		MessageDigest digest = MessageDigest.getInstance("SHA-256");
		for (long p = 0; p < size; p++) {
			digest.update(PatternChannel.at(p));
		}
		return HexFormat.of().formatHex(digest.digest());
	}

	private static StoredFile file(long size, String sha) {
		return new StoredFile(UUID.randomUUID(), UUID.randomUUID(), "a.pdf", "application/pdf", size, sha,
				FileCategory.DOCUMENT, UUID.randomUUID(), Instant.now(), null);
	}

	private static final class CountingSink extends OutputStream {

		long total;
		int maxWrite;
		MessageDigest digest;

		CountingSink() throws Exception {
			digest = MessageDigest.getInstance("SHA-256");
		}

		@Override
		public void write(int b) {
			throw new AssertionError("single-byte writes are not expected");
		}

		@Override
		public void write(byte[] b, int off, int len) {
			total += len;
			maxWrite = Math.max(maxWrite, len);
			digest.update(b, off, len);
		}
	}

	@Test
	void streamsAFileOfTheMaximumSizeWithBoundedBuffersAndAnIntactHash() throws Exception {
		String sha = hashOf(TEN_MB);
		StoredFile stored = file(TEN_MB, sha);
		PatternChannel channel = new PatternChannel(TEN_MB);
		AtomicInteger completed = new AtomicInteger();
		CountingSink sink = new CountingSink();

		assertThat(VerifiedDownload.check(channel, stored)).isNull();
		channel.position(0);
		try (VerifiedDownload download = new VerifiedDownload(stored, channel, completed::incrementAndGet,
				problem -> {
					throw new AssertionError(problem);
				})) {
			download.writeTo(sink);
		}

		assertThat(sink.total).isEqualTo(TEN_MB);
		assertThat(HexFormat.of().formatHex(sink.digest.digest())).isEqualTo(sha);
		assertThat(channel.maxRead).isLessThanOrEqualTo(VerifiedDownload.BUFFER_SIZE);
		assertThat(sink.maxWrite).isLessThanOrEqualTo(VerifiedDownload.BUFFER_SIZE);
		assertThat(completed).hasValue(1);
		assertThat(channel.closed).isTrue();
	}

	@Test
	void aCorruptedByteIsDetectedByTheFirstPassBeforeAnythingCouldBeSent() throws Exception {
		long size = 300_000;
		StoredFile stored = file(size, hashOf(size));
		PatternChannel corrupted = new PatternChannel(size);
		corrupted.flipAt = 123_456;

		assertThat(VerifiedDownload.check(corrupted, stored)).isEqualTo("HASH_MISMATCH");
	}

	@Test
	void aTruncatedOrLongerFileIsDetectedByTheFirstPass() throws Exception {
		long size = 300_000;
		StoredFile stored = file(size, hashOf(size));

		assertThat(VerifiedDownload.check(new PatternChannel(size - 1), stored)).isEqualTo("HASH_MISMATCH");
		PatternChannel longer = new PatternChannel(size + 1);
		assertThat(VerifiedDownload.check(longer, stored)).isEqualTo("HASH_MISMATCH");
		assertThat(longer.position()).isLessThanOrEqualTo(size + VerifiedDownload.BUFFER_SIZE);
	}

	@Test
	void aFileAlteredBetweenThePassesAbortsAndNeverSendsTheLastChunk() throws Exception {
		long size = 300_000;
		StoredFile stored = file(size, hashOf(size));
		PatternChannel channel = new PatternChannel(size);
		assertThat(VerifiedDownload.check(channel, stored)).isNull();
		channel.flipAt = size - 5; // changed after the first pass, inside the final chunk
		AtomicReference<String> failure = new AtomicReference<>();
		AtomicInteger completed = new AtomicInteger();
		CountingSink sink = new CountingSink();
		VerifiedDownload download = new VerifiedDownload(stored, channel, completed::incrementAndGet, failure::set);

		assertThatThrownBy(() -> download.writeTo(sink)).isInstanceOf(IOException.class);
		download.close();

		assertThat(failure).hasValue("HASH_MISMATCH");
		assertThat(completed).hasValue(0);
		assertThat(sink.total).isLessThan(size);
		assertThat(channel.closed).isTrue();
	}

	@Test
	void aFileThatShrinksBetweenThePassesAborts() throws Exception {
		long size = 300_000;
		StoredFile stored = file(size, hashOf(size));
		AtomicReference<String> failure = new AtomicReference<>();
		VerifiedDownload download = new VerifiedDownload(stored, new PatternChannel(size - 10), () -> {
		}, failure::set);

		assertThatThrownBy(() -> download.writeTo(new CountingSink())).isInstanceOf(IOException.class);

		assertThat(failure).hasValue("HASH_MISMATCH");
	}
}
