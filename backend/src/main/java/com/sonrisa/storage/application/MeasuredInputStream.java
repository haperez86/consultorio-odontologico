package com.sonrisa.storage.application;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HexFormat;

/** Counts bytes and computes SHA-256 while they stream by; aborts as soon as the size limit is exceeded. */
final class MeasuredInputStream extends FilterInputStream {

	private final MessageDigest digest;
	private final long maxBytes;
	private long count;

	MeasuredInputStream(InputStream in, MessageDigest digest, long maxBytes) {
		super(in);
		this.digest = digest;
		this.maxBytes = maxBytes;
	}

	@Override
	public int read() throws IOException {
		int b = super.read();
		if (b >= 0) {
			account(1);
			digest.update((byte) b);
		}
		return b;
	}

	@Override
	public int read(byte[] buffer, int off, int len) throws IOException {
		int n = super.read(buffer, off, len);
		if (n > 0) {
			account(n);
			digest.update(buffer, off, n);
		}
		return n;
	}

	@Override
	public long skip(long n) throws IOException {
		throw new IOException("skip is not supported");
	}

	@Override
	public boolean markSupported() {
		return false;
	}

	private void account(int n) {
		count += n;
		if (count > maxBytes) {
			throw new FileRejectedException(FileRejectedException.Reason.TOO_LARGE);
		}
	}

	long count() {
		return count;
	}

	String sha256Hex() {
		return HexFormat.of().formatHex(digest.digest());
	}
}
