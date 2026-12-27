package com.dcp.api_service.v1.subscriptions;

import com.dcp.api_service.service.BatchProcessingService;
import com.dcp.api_service.service.UserProblemService;
import com.dcp.api_service.v1.subscriptions.service.SubscriptionService;
import com.dcp.api_service.v1.users.entities.User;
import com.dcp.api_service.v1.users.repository.UserRepository;
import com.dcp.api_service.v1.users.repository.UserStudyPlanRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Intent: on a database made from the committed schema, a visitor can subscribe and can unsubscribe from the
// link in an email. Needs that database, given by the DB_* variables; every record here is made up.
@SpringBootTest(properties = "properties.services.mail.url=http://mail.invalid")
@AutoConfigureMockMvc
// The test profile skips the security rule, and CI passes it as a system property
@TestPropertySource(properties = "spring.profiles.active=")
class SignUpAndUnsubscribeTest {

	private static final String SUBSCRIBE = "/api/v1/subscriptions/subscribe";
	private static final String UNSUBSCRIBE = "/api/v1/subscriptions/unsubscribe";
	private static final int MADE_UP_QUESTION = -1;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private RestTemplate restTemplate;

	@Autowired
	private SubscriptionService subscriptionService;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private UserProblemService userProblemService;

	@Autowired
	private BatchProcessingService batchProcessingService;

	@SpyBean
	private UserStudyPlanRepository userStudyPlanRepository;

	private final List<Long> createdUsers = new ArrayList<>();

	@AfterEach
	void removeMadeUpRows() {
		createdUsers.forEach(id -> jdbc.update("DELETE FROM users WHERE id = ?", id));
		jdbc.update("DELETE FROM leetcode.study_plan_problems WHERE problem_id IN " +
			"(SELECT id FROM leetcode.problems WHERE question_id = ?)", MADE_UP_QUESTION);
		jdbc.update("DELETE FROM leetcode.problems WHERE question_id = ?", MADE_UP_QUESTION);
	}

	// Rolled back, so emptying the study plans harms no database this is pointed at
	@Test
	@Transactional
	void signsUpANewAddressBeforeAnyStudyPlanIsLoaded() throws Exception {
		jdbc.update("DELETE FROM user_study_plan_problems");
		jdbc.update("DELETE FROM user_study_plans");
		jdbc.update("DELETE FROM user_subscriptions");
		jdbc.update("DELETE FROM leetcode.study_plan_problems");
		jdbc.update("DELETE FROM leetcode.study_plans");
		String email = newAddress();

		// Not by request: the thread that stores those cannot see this test's uncommitted deletes, and waits on them
		subscriptionService.register(email, "UTC");
		userStudyPlanRepository.flush(); // inside this test's transaction nothing has committed yet

		long id = idOf(email);
		assertTrue(jdbc.queryForObject("SELECT is_subscribed FROM users WHERE id = ?", Boolean.class, id));
		assertEquals(1, rows("user_subscriptions", id));
		assertEquals(1, rows("user_study_plans", id));

		// The daily job reaching a plan with no problems yet must not close it
		userProblemService.processUserProblem(userRepository.findByEmail(email), new HashMap<>());
		userStudyPlanRepository.flush();
		assertNull(jdbc.queryForObject("SELECT finished_at FROM user_study_plans WHERE user_id = ?",
			java.sql.Timestamp.class, id));
	}

	@Test
	void aSignUpThatFailsPartWayStoresNothingAndARetryCompletes() throws Exception {
		String email = newAddress();
		String body = "{\"email\":\"" + email + "\",\"timezone\":\"UTC\"}";
		doThrow(new DataAccessResourceFailureException("the last write fails")).when(userStudyPlanRepository).save(any());

		subscribe(body);
		verify(userStudyPlanRepository, timeout(5000)).save(any());

		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, email));

		reset(userStudyPlanRepository);
		subscribe(body);

		assertEquals(1, rows("user_study_plans", idOf(email)));
	}

	@Test
	void aSignUpCannotChangeAnotherSubscriber() throws Exception {
		String first = newAddress();
		long firstId = signUp(first);
		String token = tokenOf(firstId);
		String second = newAddress();

		subscribe("{\"id\":" + firstId + ",\"email\":\"" + second + "\",\"premium\":true," +
			"\"unsubscribeToken\":\"chosen-by-caller\",\"subscriptions\":[],\"studyPlans\":[]}");

		long secondId = idOf(second);
		assertEquals(first, emailOf(firstId));
		assertEquals(token, tokenOf(firstId));
		assertEquals(false, jdbc.queryForObject("SELECT is_premium FROM users WHERE id = ?", Boolean.class, secondId));
		assertTrue(!tokenOf(secondId).equals("chosen-by-caller"));
	}

	@Test
	void openingTheEmailedLinkChangesNothingAndItsButtonUnsubscribes() throws Exception {
		String email = newAddress();
		long id = signUp(email);
		String link = UNSUBSCRIBE + "?token=" + tokenOf(id);

		mockMvc.perform(get(link))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
			.andExpect(content().string(containsString("<form method=\"post\">")));
		assertEquals(email, emailOf(id));
		assertEquals(1, rows("user_study_plans", id));

		mockMvc.perform(post(link)).andExpect(status().isOk());

		assertTrue(emailOf(id).startsWith("anonymized-"));
		assertEquals(0, rows("user_subscriptions", id));
		assertEquals(0, rows("user_study_plans", id));
		mockMvc.perform(post(link)).andExpect(status().isBadRequest());
	}

	// A mail scanner may send HEAD for every link it sees
	@Test
	void aHeadRequestForTheEmailedLinkIsAnsweredAndChangesNothing() throws Exception {
		String email = newAddress();
		long id = signUp(email);
		String token = tokenOf(id);

		mockMvc.perform(head(UNSUBSCRIBE + "?token=" + token)).andExpect(status().isOk());

		assertEquals(email, emailOf(id));
		assertEquals(token, tokenOf(id));
		assertEquals(1, rows("user_subscriptions", id));
		assertEquals(1, rows("user_study_plans", id));
	}

	@Test
	void theDailyEmailCarriesATokenThatStillUnsubscribes() throws Exception {
		String email = newAddress();
		long id = signUp(email);
		jdbc.update("INSERT INTO leetcode.problems (question_id, title, slug) VALUES (?, 'Made Up', 'made-up')",
			MADE_UP_QUESTION);
		jdbc.update("INSERT INTO leetcode.study_plan_problems (study_plan_id, problem_id) " +
			"SELECT s.id, p.id FROM leetcode.study_plans s, leetcode.problems p " +
			"WHERE s.slug = 'leetcode-75' AND p.question_id = ?", MADE_UP_QUESTION);
		// A link about to die: sending must renew it
		jdbc.update("UPDATE users SET unsubscribe_token_expires_at = LOCALTIMESTAMP + INTERVAL '1 minute' WHERE id = ?", id);
		String token = tokenOf(id);

		MockRestServiceServer mail = MockRestServiceServer.bindTo(restTemplate).build();
		mail.expect(requestTo(startsWith("http://mail.invalid/api/v1/mail/problem/")))
			.andExpect(method(HttpMethod.POST))
			.andExpect(jsonPath("$.unsubscribeToken").value(token))
			.andExpect(jsonPath("$.premium").value(false))
			.andRespond(withSuccess("<p>made up</p>", MediaType.TEXT_HTML));
		mail.expect(requestTo("http://mail.invalid/api/v1/mail/send"))
			.andExpect(method(HttpMethod.POST))
			.andExpect(jsonPath("$.to").value(email))
			.andRespond(withSuccess());

		// Loaded outside any request, as the scheduled job does
		userProblemService.processUserProblem(userRepository.findByEmail(email), new HashMap<>());

		mail.verify();
		assertTrue(linkOutlastsTheLaw(id));
		mockMvc.perform(post(UNSUBSCRIBE + "?token=" + token)).andExpect(status().isOk());
	}

	@Test
	void aNewSubscribersLinkOutlastsTheLaw() throws Exception {
		assertTrue(linkOutlastsTheLaw(signUp(newAddress())));
	}

	@Test
	void aBatchThatStartedEarlierDoesNotRestoreAnUnsubscribedAddress() throws Exception {
		String email = newAddress();
		long id = signUp(email);
		User loadedBefore = userRepository.findByEmail(email);

		mockMvc.perform(post(UNSUBSCRIBE + "?token=" + tokenOf(id))).andExpect(status().isOk());
		batchProcessingService.processBatch(new PageImpl<>(List.of(loadedBefore)), user -> {
		});

		assertTrue(emailOf(id).startsWith("anonymized-"));
	}

	private void subscribe(String body) throws Exception {
		mockMvc.perform(post(SUBSCRIBE).contentType(MediaType.APPLICATION_JSON).content(body))
			.andExpect(status().isAccepted());
	}

	private long signUp(String email) throws Exception {
		subscribe("{\"email\":\"" + email + "\",\"timezone\":\"UTC\"}");
		return idOf(email);
	}

	private static String newAddress() {
		return UUID.randomUUID() + "@example.test";
	}

	// Waits, because a sign-up is stored after its answer; all of it appears at once, being one transaction
	private long idOf(String email) {
		long id = await().pollInSameThread().until(
			() -> jdbc.queryForList("SELECT id FROM users WHERE email = ?", Long.class, email), hasSize(1)).get(0);
		createdUsers.add(id);
		return id;
	}

	private String emailOf(long id) {
		return jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, id);
	}

	private String tokenOf(long id) {
		return jdbc.queryForObject("SELECT unsubscribe_token FROM users WHERE id = ?", String.class, id);
	}

	// The United States asks for 30 days after an email is sent (CAN-SPAM), Canada for 60 (CASL)
	private boolean linkOutlastsTheLaw(long id) {
		return jdbc.queryForObject("SELECT unsubscribe_token_expires_at > LOCALTIMESTAMP + INTERVAL '60 days' " +
			"FROM users WHERE id = ?", Boolean.class, id);
	}

	private int rows(String table, long userId) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE user_id = ?", Integer.class, userId);
	}
}
