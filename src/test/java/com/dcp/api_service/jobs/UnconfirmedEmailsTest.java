package com.dcp.api_service.jobs;

import com.dcp.api_service.v1.mail.entities.Email;
import com.dcp.api_service.v1.mail.service.MailService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.HttpServerErrorException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Intent: the bug this fixes - an email the mail-service answered with an error may have been delivered all the same.
// The mail-service delivers the same email once in 24 hours, so the daily job asks for that same email again within
// them, and a lasting refusal is not asked for without end.
// Needs a database made from schema.sql, given by the DB_* variables; every record here is made up.
@SpringBootTest
@AutoConfigureMockMvc
// The test profile skips the security rules, and the test command passes it as a system property
@TestPropertySource(properties = {"spring.profiles.active=", "DCP_SERVICE_TOKEN=made-up-secret"})
class UnconfirmedEmailsTest {

	private static final String SILENT = "silent@unconfirmed-emails.example.test";
	private static final String FINE = "fine@unconfirmed-emails.example.test";
	private static final String PLAN = "unconfirmed-emails-made-up";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@MockBean
	private MailService mailService;

	// Holds what the job schedules, so a test starts a round itself in place of waiting hours
	@MockBean
	private TaskScheduler taskScheduler;

	private final List<Email> askedFor = new ArrayList<>();
	private boolean confirming;
	private int roundsStarted;

	@BeforeEach
	void storeMadeUpSubscribers() {
		// The job marks everyone it finds as mailed, which would be wrong for a real subscriber
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class),
			"run this against a throwaway database: it already holds subscribers");

		jdbc.update("INSERT INTO leetcode.study_plans (slug, name) VALUES (?, 'Made up')", PLAN);
		jdbc.update("INSERT INTO leetcode.problems (question_id, title, slug) VALUES " +
			"(-21, 'Made up one', 'made-up-one'), (-22, 'Made up two', 'made-up-two')");
		jdbc.update("INSERT INTO leetcode.study_plan_problems (study_plan_id, problem_id) " +
			"SELECT s.id, p.id FROM leetcode.study_plans s, leetcode.problems p " +
			"WHERE s.slug = ? AND p.question_id IN (-21, -22) ORDER BY p.id", PLAN);
		subscribe(SILENT);

		when(mailService.getEmailContentForProblem(anyString(), any(), anyBoolean())).thenAnswer(call ->
			"<p>%s, solution %s, link %s</p>".formatted(call.getArgument(0), call.getArgument(2), call.getArgument(1)));
		doAnswer(call -> {
			Email email = call.getArgument(0);
			synchronized (askedFor) {
				askedFor.add(email);
			}

			if (!confirming && email.getTo().equals(SILENT)) {
				throw HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", HttpHeaders.EMPTY,
					"Email not sent: timeout".getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
			}

			return null;
		}).when(mailService).sendEmail(any());
	}

	@AfterEach
	void removeMadeUpRows() {
		jdbc.update("DELETE FROM users WHERE email LIKE '%@unconfirmed-emails.example.test' OR is_anonymized");
		jdbc.update("DELETE FROM leetcode.study_plan_problems WHERE study_plan_id IN " +
			"(SELECT id FROM leetcode.study_plans WHERE slug = ?)", PLAN);
		jdbc.update("DELETE FROM leetcode.problems WHERE question_id IN (-21, -22)");
		jdbc.update("DELETE FROM leetcode.study_plans WHERE slug = ?", PLAN);
	}

	@Test
	void asksAgainForOnlyTheUnconfirmedEmailUntilItIsConfirmed() throws Exception {
		subscribe(FINE);
		runDailyJob();

		confirming = true;
		startNextRound();

		assertThat(askedFor).extracting(Email::getTo).containsExactlyInAnyOrder(FINE, SILENT, SILENT);
		assertSameEmail(askedForFrom(SILENT));
		assertEquals(List.of("made-up-one PROBLEM_SENT"), recorded(SILENT));
		assertThat(scheduledRounds()).hasSize(1);
	}

	// By the first round the solution to yesterday's problem is due as well, and it comes first in the plan
	@Test
	void asksAgainForTheEmailItChoseWhenAnotherHasComeDueSince() throws Exception {
		jdbc.update("UPDATE users SET is_premium = true WHERE email = ?", SILENT);
		recordProblemOneAsSent("23 hours 30 minutes");
		runDailyJob();

		jdbc.update("UPDATE user_seen_problems SET problem_sent_at = problem_sent_at - INTERVAL '1 hour'");
		confirming = true;
		startNextRound();

		assertSameEmail(askedForFrom(SILENT));
		assertEquals(List.of("made-up-one PROBLEM_SENT", "made-up-two PROBLEM_SENT"), recorded(SILENT));
	}

	@Test
	void asksAgainForASolution() throws Exception {
		jdbc.update("UPDATE users SET is_premium = true WHERE email = ?", SILENT);
		recordProblemOneAsSent("25 hours");
		runDailyJob();

		confirming = true;
		startNextRound();

		assertSameEmail(askedForFrom(SILENT));
		assertEquals("Daily Coding Problem Solution - Made up one", askedFor.getLast().getSubject());
		assertEquals(List.of("made-up-one SOLUTION_SENT"), recorded(SILENT));
	}

	@Test
	void doesNotAskAgainForSomeoneWhoUnsubscribedSince() throws Exception {
		runDailyJob();
		String token = jdbc.queryForObject("SELECT unsubscribe_token FROM users WHERE email = ?", String.class, SILENT);
		mockMvc.perform(post("/api/v1/subscriptions/unsubscribe?token=" + token)).andExpect(status().isOk());

		startNextRound();

		assertThat(askedFor).extracting(Email::getTo).containsExactly(SILENT);
		assertThat(scheduledRounds()).hasSize(1);
	}

	@Test
	void stopsAskingWellWithinADayWhenTheEmailIsNeverConfirmed() throws Exception {
		Instant before = Instant.now();
		runDailyJob();

		// One more than the job should schedule, so a job that never stops fails here in place of running on
		while (roundsStarted < scheduledRounds().size() && roundsStarted < 5) {
			startNextRound();
		}

		assertThat(scheduledRounds()).extracting(at -> Duration.between(before, at).toHours()).containsExactly(1L, 3L, 7L, 15L);
		assertThat(askedForFrom(SILENT)).hasSize(5);
		assertThat(recorded(SILENT)).isEmpty();
	}

	private void subscribe(String email) {
		jdbc.update("INSERT INTO users (email, timezone, is_subscribed, unsubscribe_token, " +
			"unsubscribe_token_expires_at) VALUES (?, 'UTC', true, 'made-up-' || md5(?), LOCALTIMESTAMP - INTERVAL '1 day')",
			email, email);
		jdbc.update("INSERT INTO user_study_plans (user_id, study_plan_id) " +
			"SELECT u.id, s.id FROM users u, leetcode.study_plans s WHERE u.email = ? AND s.slug = ?", email, PLAN);
	}

	private void recordProblemOneAsSent(String ago) {
		jdbc.update("INSERT INTO user_seen_problems (user_id, problem_id, status, problem_sent_at) " +
			"SELECT u.id, p.id, 'PROBLEM_SENT', LOCALTIMESTAMP - ?::interval FROM users u, leetcode.problems p " +
			"WHERE u.email = ? AND p.question_id = -21", ago, SILENT);
	}

	private void runDailyJob() throws Exception {
		mockMvc.perform(get("/api/v1/jobs/cron/run/send_daily_coding_problems")
				.header("Authorization", "Bearer made-up-secret"))
			.andExpect(status().isOk());
	}

	private List<Instant> scheduledRounds() {
		ArgumentCaptor<Instant> at = ArgumentCaptor.forClass(Instant.class);
		verify(taskScheduler, atLeast(0)).schedule(any(Runnable.class), at.capture());
		return at.getAllValues();
	}

	private void startNextRound() {
		ArgumentCaptor<Runnable> round = ArgumentCaptor.forClass(Runnable.class);
		verify(taskScheduler, atLeast(0)).schedule(round.capture(), any(Instant.class));
		assertThat(round.getAllValues()).as("rounds the job scheduled").hasSizeGreaterThan(roundsStarted);
		round.getAllValues().get(roundsStarted++).run();
	}

	private List<Email> askedForFrom(String subscriber) {
		return askedFor.stream().filter(email -> email.getTo().equals(subscriber)).toList();
	}

	// The mail-service knows a repeat by the recipient, subject and content, which holds the unsubscribe token
	private static void assertSameEmail(List<Email> emails) {
		assertThat(emails).hasSize(2);
		assertThat(emails.getLast()).usingRecursiveComparison().isEqualTo(emails.getFirst());
	}

	private List<String> recorded(String subscriber) {
		return jdbc.queryForList("SELECT p.slug || ' ' || s.status FROM user_seen_problems s " +
			"JOIN users u ON u.id = s.user_id JOIN leetcode.problems p ON p.id = s.problem_id " +
			"WHERE u.email = ? ORDER BY p.question_id DESC", String.class, subscriber);
	}
}
