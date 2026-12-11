package com.sonrisa.identity.application;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
class BootstrapAdminRunner implements ApplicationRunner {

	private final BootstrapAdminService service;

	BootstrapAdminRunner(BootstrapAdminService service) {
		this.service = service;
	}

	@Override
	public void run(ApplicationArguments args) {
		service.bootstrapIfNeeded();
	}
}
