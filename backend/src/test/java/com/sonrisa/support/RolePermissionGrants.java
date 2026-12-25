package com.sonrisa.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Permissions each role receives from the real Flyway migrations, read without a database. Only the statement shapes the
 * migrations use today are understood: any other one fails, so a new way of granting permissions cannot go unnoticed.
 */
public final class RolePermissionGrants {

	private static final Pattern STATEMENT = Pattern
			.compile("INSERT INTO (app_permission|app_role_permission)\\s*\\([^)]*\\)\\s*((?:'(?:[^']|'')*+'|[^;'])*+);");
	private static final Pattern PAIR = Pattern.compile("\\(\\s*'([^']+)'\\s*,\\s*'((?:[^']|'')*+)'\\s*\\)");
	private static final Pattern SELECT_ONE_ROLE = Pattern
			.compile("SELECT '(\\w+)', code FROM app_permission(?: WHERE code LIKE '([\\w:]+)%')?");
	private static final Pattern SELECT_SEVERAL_ROLES = Pattern.compile("SELECT r\\.role_code, p\\.code FROM \\(VALUES (.+)\\) AS r \\(role_code\\) "
			+ "CROSS JOIN app_permission p WHERE p\\.code LIKE '([\\w:]+)%'");
	private static final Pattern OTHER_WRITES = Pattern.compile("(?:DELETE FROM|UPDATE|MERGE INTO)\\s+(?:app_permission|app_role_permission)\\b");

	private static final Set<String> CATALOG = new TreeSet<>();
	private static final Map<String, Set<String>> GRANTS = new TreeMap<>();

	static {
		load();
	}

	private RolePermissionGrants() {
	}

	public static Set<String> of(String role) {
		Set<String> permissions = GRANTS.get(role);
		if (permissions == null) {
			throw new IllegalArgumentException("Role without grants: " + role);
		}
		return Collections.unmodifiableSet(permissions);
	}

	public static Set<String> roles() {
		return Collections.unmodifiableSet(GRANTS.keySet());
	}

	public static Set<String> catalog() {
		return Collections.unmodifiableSet(CATALOG);
	}

	private static void load() {
		try {
			Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/V*__*.sql");
			List<Resource> ordered = Arrays.stream(files).sorted(Comparator.comparingInt(RolePermissionGrants::version)).toList();
			for (Resource file : ordered) {
				String sql = file.getContentAsString(StandardCharsets.UTF_8).replaceAll("(?m)--.*$", "");
				if (OTHER_WRITES.matcher(sql).find()) {
					throw new IllegalStateException("Unsupported permission change in " + file.getFilename());
				}
				Matcher statement = STATEMENT.matcher(sql);
				int read = 0;
				while (statement.find()) {
					read++;
					apply(statement.group(1), statement.group(2).strip().replaceAll("\\s+", " "), file.getFilename());
				}
				if (read != sql.split("INSERT INTO (?:app_permission|app_role_permission)\\b", -1).length - 1) {
					throw new IllegalStateException("Unread permission statement in " + file.getFilename());
				}
			}
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
	}

	private static int version(Resource file) {
		String name = file.getFilename();
		return Integer.parseInt(name.substring(1, name.indexOf("__")));
	}

	private static void apply(String table, String body, String file) {
		boolean catalog = table.equals("app_permission");
		if (body.startsWith("VALUES")) {
			Matcher pair = PAIR.matcher(body);
			while (pair.find()) {
				if (catalog) {
					CATALOG.add(pair.group(1));
				}
				else {
					grant(pair.group(1), pair.group(2)::equals);
				}
			}
			return;
		}
		Matcher one = SELECT_ONE_ROLE.matcher(body);
		if (!catalog && one.matches()) {
			String prefix = one.group(2) == null ? "" : one.group(2);
			grant(one.group(1), code -> code.startsWith(prefix));
			return;
		}
		Matcher several = SELECT_SEVERAL_ROLES.matcher(body);
		if (!catalog && several.matches()) {
			Matcher role = Pattern.compile("'(\\w+)'").matcher(several.group(1));
			while (role.find()) {
				grant(role.group(1), code -> code.startsWith(several.group(2)));
			}
			return;
		}
		throw new IllegalStateException("Unsupported permission statement in " + file + ": " + body);
	}

	/** Like the database, a grant only reaches the permissions that exist when its statement runs. */
	private static void grant(String role, Predicate<String> selected) {
		List<String> codes = CATALOG.stream().filter(selected).toList();
		if (codes.isEmpty()) {
			throw new IllegalStateException("Grant without permissions for " + role);
		}
		GRANTS.computeIfAbsent(role, r -> new TreeSet<>()).addAll(codes);
	}
}
