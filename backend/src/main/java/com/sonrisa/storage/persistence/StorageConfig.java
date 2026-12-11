package com.sonrisa.storage.persistence;

import java.nio.file.Path;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.sonrisa.shared.config.SonrisaProperties;
import com.sonrisa.storage.domain.StoragePort;

@Configuration
class StorageConfig {

	@Bean
	StoragePort storagePort(SonrisaProperties properties) {
		return new FilesystemStorage(Path.of(properties.storage().root()));
	}
}
