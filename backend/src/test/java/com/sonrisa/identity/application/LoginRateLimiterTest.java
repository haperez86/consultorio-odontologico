package com.sonrisa.identity.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import com.sonrisa.shared.config.SonrisaProperties;

class LoginRateLimiterTest {

	private final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2030-01-01T00:00:00Z"));
	private final Clock clock = new Clock() {
		@Override
		public java.time.ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(java.time.ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now.get();
		}
	};

	private LoginRateLimiter limiter(int attempts, Duration window) {
		SonrisaProperties.Security security = new SonrisaProperties.Security(true, 5, Duration.ofMinutes(15), 12, 4,
				attempts, window);
		return new LoginRateLimiter(new SonrisaProperties(security, null, null, null), clock);
	}

	@Test
	void blocksAfterTheAllowanceAndRecoversWhenTheWindowPasses() {
		LoginRateLimiter limiter = limiter(2, Duration.ofMinutes(1));

		assertThat(limiter.tryAcquire("10.0.0.1")).isTrue();
		assertThat(limiter.tryAcquire("10.0.0.1")).isTrue();
		assertThat(limiter.tryAcquire("10.0.0.1")).isFalse();

		now.set(now.get().plusSeconds(61));
		assertThat(limiter.tryAcquire("10.0.0.1")).isTrue();
	}

	@Test
	void sourcesAreThrottledIndependently() {
		LoginRateLimiter limiter = limiter(1, Duration.ofMinutes(1));

		assertThat(limiter.tryAcquire("10.0.0.1")).isTrue();
		assertThat(limiter.tryAcquire("10.0.0.1")).isFalse();
		assertThat(limiter.tryAcquire("10.0.0.2")).isTrue();
	}

	@Test
	void ipv6AddressesOfTheSame64BlockShareTheAllowance() {
		LoginRateLimiter limiter = limiter(1, Duration.ofMinutes(1));

		assertThat(limiter.tryAcquire("2001:db8:1:2::1")).isTrue();
		assertThat(limiter.tryAcquire("2001:db8:1:2:ffff::9")).isFalse();
		assertThat(limiter.tryAcquire("2001:db8:1:3::1")).isTrue();
	}
}
