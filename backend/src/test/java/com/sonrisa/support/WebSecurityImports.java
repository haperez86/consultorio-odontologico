package com.sonrisa.support;

import org.springframework.context.annotation.ImportSelector;
import org.springframework.core.type.AnnotationMetadata;

/** Brings the real security rules (package-private) into web tests that run without a database. */
public class WebSecurityImports implements ImportSelector {

	@Override
	public String[] selectImports(AnnotationMetadata metadata) {
		return new String[] { "com.sonrisa.identity.security.SecurityConfig", "com.sonrisa.shared.config.SharedConfig" };
	}
}
