package com.dcp.api_service.config;

import com.dcp.api_service.config.properties.Properties;
import com.dcp.api_service.v1.subscriptions.controller.SubscriptionController;
import com.dcp.api_service.v1.subscriptions.service.SignUpQueue;
import com.dcp.api_service.v1.subscriptions.service.SubscriptionService;
import com.dcp.api_service.v1.users.controller.UserController;
import com.dcp.api_service.v1.users.service.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessResourceUsageException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.net.URI;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Intent: no unsigned request can read a subscriber's email address, subscription or unsubscribe token, and neither
// the answer to a sign-up nor the time it takes tells whether the address is already on the list.
@WebMvcTest({UserController.class, SubscriptionController.class})
@Import({WebSecurityConfig.class, Properties.class, SignUpQueue.class})
// The test profile skips the security rule, and the Bellows test check passes it as a system property
@TestPropertySource(properties = "spring.profiles.active=")
class SubscriberPrivacyTest {

	private static final String SUBSCRIBE = "/api/v1/subscriptions/subscribe";
	private static final String BODY = "{\"email\":\"ada.madeup@example.test\",\"timezone\":\"UTC\"}";
	private static final String ANSWER = "Subscription request received.";

	@Autowired
	private MockMvc mockMvc;

	@MockBean
	private UserService userService;

	@MockBean
	private SubscriptionService subscriptionService;

	@ParameterizedTest
	@CsvSource({
		"GET,  /api/v1/users",
		"GET,  /api/v1/users?page=0&size=1",
		"GET,  /api/v1/users/ada.madeup@example.test",
		"GET,  /api/v1/users/ada.madeup%40example.test",
		"GET,  /api/v1/users/premium",
		"POST, /api/v1/users?user=1"
	})
	void refusesEveryUserRoute(String method, String path) throws Exception {
		mockMvc.perform(request(HttpMethod.valueOf(method), URI.create(path)))
			.andExpect(status().isForbidden());

		verifyNoInteractions(userService);
	}

	@Test
	void subscribeReturnsNoRecordForANewAddress() throws Exception {
		expectTheOneAnswer(subscribe());
	}

	@Test
	void subscribeAnswersAKnownAddressLikeANewOne() throws Exception {
		doThrow(new DataIntegrityViolationException(
			"ERROR: duplicate key value violates unique constraint \"users_email_key\" " +
				"Detail: Key (email)=(ada.madeup@example.test) already exists."))
			.when(subscriptionService).register(any(), any());

		expectTheOneAnswer(subscribe());
	}

	// Only a new address gets this far, so a failure here must not show either
	@Test
	void subscribeAnswersAlikeWhenALaterStepFails() throws Exception {
		doThrow(new InvalidDataAccessResourceUsageException("ERROR: column \"id\" does not exist"))
			.when(subscriptionService).register(any(), any());

		expectTheOneAnswer(subscribe());
	}

	// Storing takes longer for a new address than for a known one, so an answer that waited for it would show which
	@Test
	void subscribeAnswersBeforeItStoresTheSignUp() throws Exception {
		CountDownLatch answered = new CountDownLatch(1);
		CompletableFuture<Boolean> storedAfterTheAnswer = new CompletableFuture<>();
		doAnswer(call -> storedAfterTheAnswer.complete(answered.await(2, TimeUnit.SECONDS)))
			.when(subscriptionService).register(any(), any());

		expectTheOneAnswer(subscribe());
		answered.countDown();

		assertTrue(storedAfterTheAnswer.get(10, TimeUnit.SECONDS));
	}

	@ParameterizedTest
	@CsvSource({"application/json, '{\"email\":'", "text/plain, x", "application/json, {}"})
	void subscribeQuotesNoExceptionForAnUnreadableBody(String type, String body) throws Exception {
		mockMvc.perform(post(SUBSCRIBE).contentType(MediaType.parseMediaType(type)).content(body))
			.andExpect(status().isBadRequest())
			.andExpect(content().string("Invalid subscription request."));
	}

	private ResultActions subscribe() throws Exception {
		return mockMvc.perform(post(SUBSCRIBE).contentType(MediaType.APPLICATION_JSON).content(BODY));
	}

	private void expectTheOneAnswer(ResultActions result) throws Exception {
		result.andExpect(status().isAccepted()).andExpect(content().string(ANSWER));
		verify(subscriptionService, timeout(5000)).register("ada.madeup@example.test", "UTC");
	}
}
