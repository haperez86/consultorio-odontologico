package com.sonrisa.clinic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sonrisa.support.AbstractIntegrationTest;
import com.sonrisa.support.ApiClient;

class OpeningHoursIntegrationTest extends AbstractIntegrationTest {

	private static final String URL = "/api/clinic/hours";
	private static final String MONDAY = """
			{"ranges":[{"weekday":1,"opensAt":"14:00","closesAt":"18:00"},{"weekday":1,"opensAt":"08:00","closesAt":"12:00"}]}""";

	@AfterEach
	void clear() {
		jdbc.sql("DELETE FROM clinic_opening_hours").update();
	}

	@Test
	void noHoursAreConfiguredUntilTheAdministratorSavesThem() throws Exception {
		String email = createUser("ADMIN");
		ApiClient admin = loggedIn(email);
		admin.get(URL).andExpect(status().isOk()).andExpect(jsonPath("$.ranges").isEmpty());

		admin.put(URL, MONDAY).andExpect(status().isOk())
				.andExpect(jsonPath("$.ranges[0].opensAt").value("08:00"))
				.andExpect(jsonPath("$.ranges[1].closesAt").value("18:00"));
		assertThat(auditCount("CLINIC_UPDATED", email)).isEqualTo(1);
		admin.put(URL, MONDAY).andExpect(status().isOk());
		assertThat(auditCount("CLINIC_UPDATED", email)).isEqualTo(1);

		admin.put(URL, "{\"ranges\":[]}").andExpect(status().isOk()).andExpect(jsonPath("$.ranges").isEmpty());
	}

	@Test
	void rangesThatEndBeforeTheyStartOrOverlapAreRefusedAndNothingChanges() throws Exception {
		ApiClient admin = loggedIn(createUser("ADMIN"));
		admin.put(URL, MONDAY).andExpect(status().isOk());
		for (String bad : new String[] {
				"{\"ranges\":[{\"weekday\":1,\"opensAt\":\"12:00\",\"closesAt\":\"08:00\"}]}",
				"{\"ranges\":[{\"weekday\":8,\"opensAt\":\"08:00\",\"closesAt\":\"12:00\"}]}",
				"{\"ranges\":[{\"weekday\":1,\"opensAt\":\"25:00\",\"closesAt\":\"26:00\"}]}",
				"{\"ranges\":[{\"weekday\":2,\"opensAt\":\"08:00\",\"closesAt\":\"12:00\"},{\"weekday\":2,\"opensAt\":\"11:00\",\"closesAt\":\"13:00\"}]}" }) {
			admin.put(URL, bad).andExpect(status().isBadRequest());
		}
		admin.get(URL).andExpect(jsonPath("$.ranges.length()").value(2));
	}

	@Test
	void theStaffReadsTheHoursButOnlyWhoConfiguresTheClinicChangesThem() throws Exception {
		for (String role : new String[] { "DENTIST", "ASSISTANT" }) {
			ApiClient user = loggedIn(createUser(role));
			user.get(URL).andExpect(status().isOk());
			user.put(URL, MONDAY).andExpect(status().isForbidden());
		}
		client().get(URL).andExpect(status().isUnauthorized());
	}
}
