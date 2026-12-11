package com.sonrisa.identity.domain;

import java.util.List;

public record RoleDefinition(String code, String name, String description, List<String> permissions) {
}
