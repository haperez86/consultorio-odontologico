package com.sonrisa.identity.application;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.sonrisa.shared.config.SonrisaProperties;

@Configuration
class IdentityConfig {

	@Bean
	PasswordEncoder passwordEncoder(SonrisaProperties properties) {
		return new BCryptPasswordEncoder(properties.security().bcryptStrength());
	}

	@Bean
	PasswordPolicy passwordPolicy(SonrisaProperties properties) {
		return new PasswordPolicy(properties.security().passwordMinLength());
	}

	@Bean
	TemporaryPasswordGenerator temporaryPasswordGenerator(SonrisaProperties properties) {
		return new TemporaryPasswordGenerator(properties.security().passwordMinLength());
	}
}
