package com.sonrisa.shared.web;

import java.util.List;

/** Generic page of results returned by list endpoints. {@code page} is zero-based. */
public record PageResponse<T>(List<T> items, int page, int size, long totalElements, int totalPages) {

	public static <T> PageResponse<T> of(List<T> items, int page, int size, long total) {
		int totalPages = size <= 0 ? 0 : (int) ((total + size - 1) / size);
		return new PageResponse<>(items, page, size, total, totalPages);
	}
}
