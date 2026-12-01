package com.trybenode.rung;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class HealthControllerSecurityTests {
	@Autowired
	private MockMvc mockMvc;

	@Test
	void healthEndpointIsPublic() throws Exception {
		mockMvc.perform(get("/health"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("UP"));
	}

	@Test
	void otherEndpointsStillRequireAuthentication() throws Exception {
		mockMvc.perform(get("/private"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void readinessIsPublicEvenWhenAgentIsUnavailable() throws Exception {
		mockMvc.perform(get("/ready"))
				.andExpect(result -> org.junit.jupiter.api.Assertions.assertTrue(java.util.Set.of(200, 503).contains(result.getResponse().getStatus())));
	}
}
