package com.sonrisa.identity.application;

import java.net.InetAddress;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.stereotype.Component;

import com.sonrisa.shared.config.SonrisaProperties;

/**
 * Sliding-window throttle per client (the remote address; IPv6 addresses are grouped by their /64 prefix so a
 * single block cannot rotate addresses). It complements the per-account lock: it caps how fast one source can
 * try credentials or burn bcrypt time. State is in memory, so it is per instance.
 */
@Component
public class LoginRateLimiter {

	private static final int MAX_KEYS = 100_000;

	private final Map<String, Deque<Instant>> hits = new ConcurrentHashMap<>();
	private final AtomicReference<Instant> lastPurge;
	private final int maxAttempts;
	private final Duration window;
	private final Clock clock;

	LoginRateLimiter(SonrisaProperties properties, Clock clock) {
		this.maxAttempts = properties.security().loginRateLimitAttempts();
		this.window = properties.security().loginRateLimitWindow();
		this.clock = clock;
		this.lastPurge = new AtomicReference<>(clock.instant());
	}

	/** Records an attempt and returns false when the source exceeded its allowance for the current window. */
	public boolean tryAcquire(String remoteAddress) {
		Instant now = clock.instant();
		purgeIfDue(now);
		String key = normalize(remoteAddress);
		if (hits.size() >= MAX_KEYS && !hits.containsKey(key)) {
			return false; // fail closed under a key-flooding attack rather than grow without bound
		}
		boolean[] allowed = new boolean[1];
		hits.compute(key, (k, queue) -> {
			Deque<Instant> q = queue != null ? queue : new ArrayDeque<>();
			evictOld(q, now.minus(window));
			if (q.size() < maxAttempts) {
				q.addLast(now);
				allowed[0] = true;
			}
			return q;
		});
		return allowed[0];
	}

	private void purgeIfDue(Instant now) {
		Instant previous = lastPurge.get();
		if (now.isBefore(previous.plus(window)) || !lastPurge.compareAndSet(previous, now)) {
			return;
		}
		Instant cutoff = now.minus(window);
		for (String key : hits.keySet()) {
			hits.computeIfPresent(key, (k, q) -> {
				evictOld(q, cutoff);
				return q.isEmpty() ? null : q;
			});
		}
	}

	private static void evictOld(Deque<Instant> queue, Instant cutoff) {
		while (!queue.isEmpty() && queue.peekFirst().isBefore(cutoff)) {
			queue.pollFirst();
		}
	}

	static String normalize(String address) {
		if (address == null || address.indexOf(':') < 0 || !address.matches("[0-9a-fA-F:.%a-zA-Z0-9]+")) {
			return String.valueOf(address);
		}
		try {
			byte[] bytes = InetAddress.getByName(address.split("%", 2)[0]).getAddress(); // literal: no DNS lookup
			if (bytes.length == 16) {
				return "v6:" + Arrays.toString(Arrays.copyOf(bytes, 8));
			}
		}
		catch (java.net.UnknownHostException ex) {
			// not a literal address: fall through and use it as is
		}
		return address;
	}
}
