package com.sonrisa.identity.domain;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * Authenticated principal stored in the session. It never carries the password hash in the session
 * (see {@link #withoutPassword()}); authorities are a snapshot, so sessions are invalidated when roles
 * or status change.
 */
public final class SonrisaUserDetails implements UserDetails, Serializable {

	@Serial
	private static final long serialVersionUID = 1L;

	private final UUID id;
	private final String username;
	private final String displayName;
	private final String passwordHash;
	private final boolean enabled;
	private final boolean mustChangePassword;
	private final Set<String> roles;
	private final Set<String> permissions;

	public SonrisaUserDetails(UUID id, String username, String displayName, String passwordHash, boolean enabled,
			boolean mustChangePassword, Set<String> roles, Set<String> permissions) {
		this.id = id;
		this.username = username;
		this.displayName = displayName;
		this.passwordHash = passwordHash;
		this.enabled = enabled;
		this.mustChangePassword = mustChangePassword;
		this.roles = Set.copyOf(roles);
		this.permissions = Set.copyOf(permissions);
	}

	public UUID id() {
		return id;
	}

	public String username() {
		return username;
	}

	public String displayName() {
		return displayName;
	}

	public boolean mustChangePassword() {
		return mustChangePassword;
	}

	public Set<String> roles() {
		return roles;
	}

	public Set<String> permissions() {
		return permissions;
	}

	public SonrisaUserDetails withoutPassword() {
		return new SonrisaUserDetails(id, username, displayName, null, enabled, mustChangePassword, roles, permissions);
	}

	public SonrisaUserDetails withMustChangePassword(boolean value) {
		return new SonrisaUserDetails(id, username, displayName, null, enabled, value, roles, permissions);
	}

	@Override
	public Collection<? extends GrantedAuthority> getAuthorities() {
		List<GrantedAuthority> authorities = new ArrayList<>();
		roles.forEach(role -> authorities.add(new SimpleGrantedAuthority("ROLE_" + role)));
		permissions.forEach(permission -> authorities.add(new SimpleGrantedAuthority(permission)));
		return authorities;
	}

	@Override
	public String getPassword() {
		return passwordHash;
	}

	@Override
	public String getUsername() {
		return username;
	}

	@Override
	public boolean isEnabled() {
		return enabled;
	}

	@Override
	public String toString() {
		return "SonrisaUserDetails[id=" + id + ", username=" + username + "]";
	}
}
