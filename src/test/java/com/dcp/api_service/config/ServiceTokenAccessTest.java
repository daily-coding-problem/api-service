package com.dcp.api_service.config;

import com.dcp.api_service.config.properties.Properties;
import com.dcp.api_service.jobs.AnonymizedUserCleanupHandler;
import com.dcp.api_service.jobs.EmailJobHandler;
import com.dcp.api_service.jobs.TokenHandler;
import com.dcp.api_service.v1.jobs.controller.CronJobController;
import com.dcp.api_service.v1.leetcode.controller.ProblemController;
import com.dcp.api_service.v1.leetcode.controller.StudyPlanController;
import com.dcp.api_service.v1.leetcode.entities.Problem;
import com.dcp.api_service.v1.leetcode.entities.StudyPlan;
import com.dcp.api_service.v1.leetcode.service.ProblemService;
import com.dcp.api_service.v1.leetcode.service.StudyPlanService;
import com.dcp.api_service.v1.subscriptions.controller.SubscriptionController;
import com.dcp.api_service.v1.subscriptions.service.SubscriptionService;
import com.dcp.api_service.v1.users.controller.UserController;
import com.dcp.api_service.v1.users.entities.User;
import com.dcp.api_service.v1.users.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Intent: an unsigned request cannot change a subscriber, add or change a problem or study plan, or start a job;
// reads of problems and study plans, subscribe and unsubscribe stay open to visitors.
@WebMvcTest({CronJobController.class, ProblemController.class, StudyPlanController.class,
	SubscriptionController.class, UserController.class})
@Import({WebSecurityConfig.class, Properties.class})
// The test profile skips the security rules, and the test command passes it as a system property
@TestPropertySource(properties = {"spring.profiles.active=", "DCP_SERVICE_TOKEN=made-up-secret"})
class ServiceTokenAccessTest {

	private static final String SIGNED = "Bearer made-up-secret";
	private static final String PROBLEM = "{\"questionId\":1,\"title\":\"Made-up\",\"slug\":\"made-up\"}";

	@Autowired
	private MockMvc mockMvc;

	@MockBean
	private EmailJobHandler emailJobHandler;
	@MockBean
	private TokenHandler tokenHandler;
	@MockBean
	private AnonymizedUserCleanupHandler anonymizedUserCleanupHandler;
	@MockBean
	private ProblemService problemService;
	@MockBean
	private StudyPlanService studyPlanService;
	@MockBean
	private SubscriptionService subscriptionService;
	@MockBean
	private UserService userService;

	@ParameterizedTest
	@CsvSource({
		"GET,    /api/v1/jobs/cron/run/send_daily_coding_problems",
		"GET,    /api/v1/jobs/cron/run/generate_unsubscribe_token",
		"GET,    /api/v1/jobs/cron/run/anonymize_user_data_cleanup",
		"HEAD,   /api/v1/jobs/cron/run/generate_unsubscribe_token",
		"POST,   /api/v1/problems",
		"PUT,    /api/v1/problems/made-up",
		"DELETE, /api/v1/problems/made-up",
		"POST,   /api/v1/study-plans",
		"GET,    /api/v1/a-route-added-later"
	})
	void refusesAnUnsignedCaller(String method, String path) throws Exception {
		for (String header : new String[]{null, "Bearer wrong-secret", "Bearer MADE-UP-SECRET", "Basic made-up-secret",
			"made-up-secret", SIGNED + "x"}) {
			MockHttpServletRequestBuilder call = json(method, path, PROBLEM);

			if (header != null) {
				call.header("Authorization", header);
			}

			mockMvc.perform(call).andExpect(status().isForbidden());
		}

		verifyNoInteractions(emailJobHandler, tokenHandler, anonymizedUserCleanupHandler,
			problemService, studyPlanService, userService, subscriptionService);
	}

	@Test
	void letsASignedCallerStartAJob() throws Exception {
		mockMvc.perform(signed("GET", "/api/v1/jobs/cron/run/generate_unsubscribe_token", ""))
			.andExpect(status().isOk());

		verify(tokenHandler).handleExpiredTokens();
	}

	@Test
	void readsTheSchemeNameInAnyCase() throws Exception {
		mockMvc.perform(json("GET", "/api/v1/jobs/cron/run/generate_unsubscribe_token", "")
				.header("Authorization", "bearer made-up-secret"))
			.andExpect(status().isOk());
	}

	@Test
	void letsASignedCallerAddAndChangeProblemsAndStudyPlans() throws Exception {
		when(problemService.updateProblem(any(), any())).thenReturn(new Problem());

		mockMvc.perform(signed("POST", "/api/v1/problems", PROBLEM)).andExpect(status().isCreated());
		mockMvc.perform(signed("PUT", "/api/v1/problems/made-up", PROBLEM)).andExpect(status().isOk());
		mockMvc.perform(signed("POST", "/api/v1/study-plans", "{\"slug\":\"made-up\"}")).andExpect(status().isOk());

		verify(problemService).saveProblem(any(Problem.class));
		verify(studyPlanService).saveStudyPlan(any(StudyPlan.class));
	}

	@Test
	void keepsSubscriberRecordsFromASignedCaller() throws Exception {
		mockMvc.perform(signed("GET", "/api/v1/users", "")).andExpect(status().isForbidden());

		verifyNoInteractions(userService);
	}

	@ParameterizedTest
	@CsvSource({
		"GET,  /api/v1/problems",
		"HEAD, /api/v1/problems",
		"GET,  /api/v1/study-plans"
	})
	void keepsPublicReadsOpen(String method, String path) throws Exception {
		mockMvc.perform(request(HttpMethod.valueOf(method), URI.create(path))).andExpect(status().isOk());
	}

	@ParameterizedTest
	@CsvSource({
		"/api/v1/problems/made-up",
		"/api/v1/problems/random",
		"/api/v1/study-plans/made-up"
	})
	void keepsPublicReadsOfOneRecordOpen(String path) throws Exception {
		when(problemService.getProblemBySlug("made-up")).thenReturn(new Problem());
		when(problemService.getRandomProblem()).thenReturn(new Problem());
		when(studyPlanService.getStudyPlanBySlug("made-up")).thenReturn(new StudyPlan());

		mockMvc.perform(request(HttpMethod.GET, URI.create(path))).andExpect(status().isOk());
	}

	@Test
	void keepsUnsubscribeOpen() throws Exception {
		// The token is unknown, so the route itself answers rather than the access rules
		mockMvc.perform(post("/api/v1/subscriptions/unsubscribe").param("token", "unknown"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void subscribeTakesOnlyTheEmailAndTimezoneFromAVisitor() throws Exception {
		mockMvc.perform(json("POST", "/api/v1/subscriptions/subscribe",
				"{\"id\":1,\"email\":\"mallory.madeup@example.test\",\"timezone\":\"UTC\",\"premium\":true,"
					+ "\"unsubscribeToken\":\"chosen\",\"subscriptions\":[],\"studyPlans\":[]}"))
			.andExpect(status().isAccepted());

		ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
		verify(userService).saveUser(saved.capture());
		assertNull(saved.getValue().getId());
		assertFalse(saved.getValue().isPremium());
		assertNull(saved.getValue().getUnsubscribeToken());
		assertNull(saved.getValue().getSubscriptions());
		assertEquals("mallory.madeup@example.test", saved.getValue().getEmail());
		assertEquals("UTC", saved.getValue().getTimezone());
	}

	private MockHttpServletRequestBuilder json(String method, String path, String body) {
		return request(HttpMethod.valueOf(method), URI.create(path))
			.contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private MockHttpServletRequestBuilder signed(String method, String path, String body) {
		return json(method, path, body).header("Authorization", SIGNED);
	}
}
