package com.sonrisa.shared.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.unit.DataSize;

/** Typed view of the {@code sonrisa.*} properties. */
@ConfigurationProperties("sonrisa")
public record SonrisaProperties(
		@DefaultValue Security security,
		@DefaultValue Clinic clinic,
		@DefaultValue Bootstrap bootstrap,
		@DefaultValue Storage storage) {

	public record Security(
			@DefaultValue("true") boolean secureCookie,
			@DefaultValue("5") int maxFailedAttempts,
			@DefaultValue("15m") Duration lockDuration,
			@DefaultValue("12") int passwordMinLength,
			@DefaultValue("10") int bcryptStrength,
			@DefaultValue("20") int loginRateLimitAttempts,
			@DefaultValue("1m") Duration loginRateLimitWindow) {
	}

	/** Private file storage: {@code root} must never be inside a directory served statically. */
	public record Storage(
			@DefaultValue("./var/storage") String root,
			@DefaultValue("10MB") DataSize maxSize,
			@DefaultValue("24h") Duration orphanGrace,
			@DefaultValue("detect") String orphanAction,
			@DefaultValue("false") boolean reconcileEnabled,
			@DefaultValue("0 30 3 * * *") String reconcileCron) {

		/** True when orphaned files must be moved to quarantine instead of only reported. */
		public boolean quarantineOrphans() {
			return "quarantine".equalsIgnoreCase(orphanAction);
		}
	}

	public record Clinic(@DefaultValue("") String displayName) {
	}

	/** Initial administrator. The password must never be logged or printed. */
	public record Bootstrap(@DefaultValue("") String adminUsername, @DefaultValue("") String adminEmail, @DefaultValue("") String adminPassword) {

		@Override
		public String toString() {
			return "Bootstrap[adminUsername=" + adminUsername + ", adminEmail=" + adminEmail + ", adminPassword=<redacted>]";
		}
	}
}
