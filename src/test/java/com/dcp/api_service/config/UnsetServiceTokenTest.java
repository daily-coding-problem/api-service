package com.dcp.api_service.config;

import com.dcp.api_service.config.properties.Properties;
import com.dcp.api_service.v1.leetcode.controller.StudyPlanController;
import com.dcp.api_service.v1.leetcode.service.StudyPlanService;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Intent: when DCP_SERVICE_TOKEN is unset, the protected routes refuse everyone.
@WebMvcTest(StudyPlanController.class)
@Import({WebSecurityConfig.class, Properties.class})
// Set empty rather than left out, so a token in the machine's environment cannot reach this test
@TestPropertySource(properties = {"spring.profiles.active=", "DCP_SERVICE_TOKEN="})
class UnsetServiceTokenTest {

	@Autowired
	private MockMvc mockMvc;

	@MockBean
	private StudyPlanService studyPlanService;

	@ParameterizedTest
	@ValueSource(strings = {"Bearer ", "Bearer", "Bearer null", "Bearer made-up-secret"})
	void refusesEveryCaller(String header) throws Exception {
		mockMvc.perform(post("/api/v1/study-plans").contentType(MediaType.APPLICATION_JSON).content("{}")
				.header("Authorization", header))
			.andExpect(status().isForbidden());

		verifyNoInteractions(studyPlanService);
	}
}
