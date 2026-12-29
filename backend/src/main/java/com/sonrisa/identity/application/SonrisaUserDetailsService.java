package com.sonrisa.identity.application;

import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.identity.domain.Usernames;
import com.sonrisa.identity.persistence.UserRepository;

/**
 * Required so Spring Boot does not create its default in-memory user. Login itself goes through
 * {@link AuthService}, which also handles lockout and auditing.
 */
@Service
class SonrisaUserDetailsService implements UserDetailsService {

	private final UserRepository users;

	SonrisaUserDetailsService(UserRepository users) {
		this.users = users;
	}

	@Override
	@Transactional(readOnly = true)
	public UserDetails loadUserByUsername(String username) {
		return users.findByUsername(Usernames.normalize(username))
				.map(u -> new SonrisaUserDetails(u.id(), u.username(), u.displayName(), u.passwordHash(), u.enabled(),
						u.mustChangePassword(), users.findRoleCodes(u.id()), users.findPermissionCodes(u.id())))
				.orElseThrow(() -> new UsernameNotFoundException("Usuario no encontrado"));
	}
}
