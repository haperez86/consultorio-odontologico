package com.sonrisa.identity.application;

import java.time.Clock;

import org.springframework.stereotype.Component;

import com.sonrisa.shared.config.SonrisaProperties;

/** Same per-client window as the login, counted apart so that recovery cannot spend the login allowance. */
@Component
public class PasswordResetRateLimiter {

	private final LoginRateLimiter limiter;

	PasswordResetRateLimiter(SonrisaProperties properties, Clock clock) {
		this.limiter = new LoginRateLimiter(properties, clock);
	}

	public boolean tryAcquire(String remoteAddress) {
		return limiter.tryAcquire(remoteAddress);
	}
}
