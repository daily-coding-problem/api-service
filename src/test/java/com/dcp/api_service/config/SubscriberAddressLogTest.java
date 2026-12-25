package com.dcp.api_service.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.ExpectedCount.twice;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Intent: the user's ask - no log line holds a subscriber's email address after a sign-up, a daily mailing or an
// unsubscribe, because the log outlives the record that an unsubscribe anonymizes. After a repeated sign-up that goes
// for the PostgreSQL server's own log too.
// Needs a database made from schema.sql, given by the DB_* variables, with DB_LOG naming its server's log file;
// scripts/with-postgres.sh sets them all. Every record here is made up.
@SpringBootTest(properties = "properties.services.mail.url=http://mail.invalid")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
// The test profile skips the security rules, and the test command passes it as a system property
@TestPropertySource(properties = {"spring.profiles.active=", "DCP_SERVICE_TOKEN=made-up-secret"})
class SubscriberAddressLogTest {

	private static final String DOMAIN = "@address-log.example.test";
	private static final String PLAN = "address-log-made-up";
	private static final String MAIL = "http://mail.invalid/api/v1/mail";

	// What the mail-service passes on from Resend, worded as in https://resend.com/docs/api-reference/errors
	private static final String REFUSAL = "Email not sent: {\"statusCode\":403,\"message\":\"You can only send testing " +
		"emails to your own email address (owner" + DOMAIN + "). To send emails to other recipients, please verify a " +
		"domain at resend.com/domains, and change the `from` address to an email using this domain.\"," +
		"\"name\":\"validation_error\"}";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private RestTemplate restTemplate;

	// Holds the round that asks again for an unconfirmed email, which is an hour away
	@MockBean
	private TaskScheduler taskScheduler;

	@BeforeEach
	void storeAMadeUpPlan() {
		// The job marks everyone it finds as mailed, which would be wrong for a real subscriber
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class),
			"run this against a throwaway database: it already holds subscribers");

		jdbc.update("INSERT INTO leetcode.study_plans (slug, name) VALUES (?, 'Made up')", PLAN);
		jdbc.update("INSERT INTO leetcode.problems (question_id, title, slug) VALUES (-31, 'Made up', 'address-log')");
		jdbc.update("INSERT INTO leetcode.study_plan_problems (study_plan_id, problem_id) " +
			"SELECT s.id, p.id FROM leetcode.study_plans s, leetcode.problems p WHERE s.slug = ? AND p.question_id = -31", PLAN);
	}

	@AfterEach
	void removeMadeUpRows() {
		jdbc.update("DELETE FROM users WHERE email LIKE '%' || ? OR is_anonymized", DOMAIN);
		jdbc.update("DELETE FROM leetcode.study_plan_problems WHERE study_plan_id IN " +
			"(SELECT id FROM leetcode.study_plans WHERE slug = ?)", PLAN);
		jdbc.update("DELETE FROM leetcode.problems WHERE question_id = -31");
		jdbc.update("DELETE FROM leetcode.study_plans WHERE slug = ?", PLAN);
	}

	@Test
	void aRepeatedSignUpAndAnUnsubscribeLogNoAddress(CapturedOutput log) throws Exception {
		String email = "ada" + DOMAIN;

		signUp(email);
		signUp(email);
		// Sign-ups are handled after their answer, one at a time and in order, so once this one is stored the
		// repeated one has been handled
		signUp("bo" + DOMAIN);
		await().until(() -> jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE email = ?", Integer.class,
			"bo" + DOMAIN) == 1);
		String token = jdbc.queryForObject("SELECT unsubscribe_token FROM users WHERE email = ?", String.class, email);
		mockMvc.perform(post("/api/v1/subscriptions/unsubscribe?token=" + token)).andExpect(status().isOk());

		assertThat(log.getAll()).doesNotContain(DOMAIN);
		assertThat(databaseServerLog()).doesNotContain(DOMAIN);
	}

	@Test
	void aDailyMailingLogsNoAddress(CapturedOutput log) throws Exception {
		subscribe("mailed", false, "3 days");
		subscribe("refused", false, "3 days");
		subscribe("expired-link", false, "-1 day");
		subscribe("solution-due", true, "3 days");
		subscribe("finished", false, "3 days");
		jdbc.update("INSERT INTO user_seen_problems (user_id, problem_id, status, problem_sent_at) " +
			"SELECT u.id, p.id, 'PROBLEM_SENT', LOCALTIMESTAMP - INTERVAL '2 days' FROM users u, leetcode.problems p " +
			"WHERE u.email IN (?, ?) AND p.question_id = -31", "solution-due" + DOMAIN, "finished" + DOMAIN);
		MockRestServiceServer mail = MockRestServiceServer.bindTo(restTemplate).ignoreExpectOrder(true).build();
		mail.expect(manyTimes(), requestTo(startsWith(MAIL + "/problem/")))
			.andRespond(withSuccess("<p>made up</p>", MediaType.TEXT_HTML));
		mail.expect(twice(), requestTo(MAIL + "/send"))
			.andExpect(jsonPath("$.to").value("refused" + DOMAIN))
			.andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE).body(REFUSAL));
		mail.expect(manyTimes(), requestTo(MAIL + "/send")).andRespond(withSuccess());

		runJob("generate_unsubscribe_token");
		runJob("send_daily_coding_problems");
		ArgumentCaptor<Runnable> askAgain = ArgumentCaptor.forClass(Runnable.class);
		verify(taskScheduler).schedule(askAgain.capture(), any(Instant.class));
		askAgain.getValue().run();

		mail.verify();
		assertThat(log.getAll()).contains("Error processing user").doesNotContain(DOMAIN);
	}

	// Has the server write a line first and looks for it, because another file would hold no address either
	private String databaseServerLog() throws IOException {
		String file = System.getenv("DB_LOG");
		assertThat(file).as("DB_LOG, the database server's log file, which scripts/with-postgres.sh sets").isNotNull();
		String marker = "made-up marker " + UUID.randomUUID();
		jdbc.execute("DO $$ BEGIN RAISE LOG '" + marker + "'; END $$");

		String log = Files.readString(Path.of(file));
		assertThat(log).contains(marker);
		return log;
	}

	private void signUp(String email) throws Exception {
		mockMvc.perform(post("/api/v1/subscriptions/subscribe").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"" + email + "\",\"timezone\":\"UTC\"}"))
			.andExpect(status().isAccepted());
	}

	private void subscribe(String name, boolean premium, String linkExpiresIn) {
		jdbc.update("INSERT INTO users (email, timezone, is_subscribed, is_premium, unsubscribe_token, " +
			"unsubscribe_token_expires_at) VALUES (?, 'UTC', true, ?, ?, LOCALTIMESTAMP + ?::interval)",
			name + DOMAIN, premium, "made-up-" + name, linkExpiresIn);
		jdbc.update("INSERT INTO user_study_plans (user_id, study_plan_id) " +
			"SELECT u.id, s.id FROM users u, leetcode.study_plans s WHERE u.email = ? AND s.slug = ?", name + DOMAIN, PLAN);
	}

	private void runJob(String name) throws Exception {
		mockMvc.perform(get("/api/v1/jobs/cron/run/" + name).header("Authorization", "Bearer made-up-secret"))
			.andExpect(status().isOk());
	}
}
