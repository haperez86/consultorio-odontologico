package com.sonrisa.support;

import jakarta.servlet.http.Cookie;

import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * A minimal browser stand-in: keeps the {@code SESSION} and {@code XSRF-TOKEN} cookies and echoes the CSRF
 * token in {@code X-XSRF-TOKEN}, as the Angular client does.
 */
public class ApiClient {

	private final MockMvc mvc;
	private String session;
	private String xsrf;

	public ApiClient(MockMvc mvc) {
		this.mvc = mvc;
	}

	/** Performs a request that gets a CSRF cookie, like the SPA loading the login screen. */
	public ApiClient primeCsrf() throws Exception {
		perform(MockMvcRequestBuilders.get("/api/public/branding"), false);
		return this;
	}

	public ResultActions login(String username, String password) throws Exception {
		if (xsrf == null) {
			primeCsrf();
		}
		return post("/api/auth/login", "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
	}

	public ResultActions get(String url) throws Exception {
		return perform(MockMvcRequestBuilders.get(url), false);
	}

	public ResultActions post(String url, String json) throws Exception {
		return perform(withBody(MockMvcRequestBuilders.post(url), json), true);
	}

	public ResultActions put(String url, String json) throws Exception {
		return perform(withBody(MockMvcRequestBuilders.put(url), json), true);
	}

	/** POST that deliberately omits the CSRF header. */
	public ResultActions postWithoutCsrf(String url, String json) throws Exception {
		return perform(withBody(MockMvcRequestBuilders.post(url), json), false);
	}

	/** Sends a request built by the caller (for example multipart) with the session and the CSRF header. */
	public ResultActions send(AbstractMockHttpServletRequestBuilder<?> builder) throws Exception {
		return perform(builder, true);
	}

	public String sessionCookieValue() {
		return session;
	}

	public String xsrfToken() {
		return xsrf;
	}

	private static MockHttpServletRequestBuilder withBody(MockHttpServletRequestBuilder builder, String json) {
		return json == null ? builder : builder.contentType(MediaType.APPLICATION_JSON).content(json);
	}

	private ResultActions perform(AbstractMockHttpServletRequestBuilder<?> builder, boolean sendCsrfHeader) throws Exception {
		if (session != null) {
			builder.cookie(new Cookie("SESSION", session));
		}
		if (xsrf != null) {
			builder.cookie(new Cookie("XSRF-TOKEN", xsrf));
			if (sendCsrfHeader) {
				builder.header("X-XSRF-TOKEN", xsrf);
			}
		}
		ResultActions result = mvc.perform(builder);
		capture(result.andReturn().getResponse());
		return result;
	}

	private void capture(MockHttpServletResponse response) {
		for (String header : response.getHeaders("Set-Cookie")) {
			String pair = header.split(";", 2)[0];
			int eq = pair.indexOf('=');
			String name = pair.substring(0, eq);
			String value = pair.substring(eq + 1);
			if (name.equals("SESSION")) {
				session = value.isEmpty() ? null : value;
			}
			else if (name.equals("XSRF-TOKEN")) {
				xsrf = value.isEmpty() ? null : value;
			}
		}
	}
}
