package com.sonrisa.identity.application;

import org.springframework.stereotype.Component;

import com.sonrisa.identity.domain.SonrisaUserDetails;
import com.sonrisa.identity.domain.UserAccount;
import com.sonrisa.identity.persistence.UserRepository;

/** Builds the session principal for a user (roles and permissions come from the database). */
@Component
class IdentityAssembler {

	private final UserRepository users;

	IdentityAssembler(UserRepository users) {
		this.users = users;
	}

	SonrisaUserDetails principalFor(UserAccount user) {
		return new SonrisaUserDetails(user.id(), user.username(), user.displayName(), null, user.enabled(),
				user.mustChangePassword(), users.findRoleCodes(user.id()), users.findPermissionCodes(user.id()));
	}
}
