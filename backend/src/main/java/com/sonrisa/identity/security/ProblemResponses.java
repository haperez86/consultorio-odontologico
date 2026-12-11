package com.sonrisa.identity.security;

import java.io.IOException;

import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;

import tools.jackson.databind.json.JsonMapper;

/** Writes {@link ProblemDetail} bodies from servlet filters, where MVC advice does not apply. */
final class ProblemResponses {

	private ProblemResponses() {
	}

	static void write(JsonMapper mapper, HttpServletResponse response, HttpStatus status, ProblemDetail problem)
			throws IOException {
		response.setStatus(status.value());
		response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
		response.setCharacterEncoding("UTF-8");
		response.getWriter().write(mapper.writeValueAsString(problem));
	}
}
