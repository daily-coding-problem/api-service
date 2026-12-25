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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Intent: the daily mailing sends to every subscriber when there is more than one, and once to each.
// Needs a database made from schema.sql, given by the DB_* variables; every record here is made up.
@SpringBootTest
@AutoConfigureMockMvc
// The test profile skips the security rules, and the test command passes it as a system property
@TestPropertySource(properties = {"spring.profiles.active=", "DCP_SERVICE_TOKEN=made-up-secret"})
class DailyMailingTest {

	// The job reads pages of 100, so this makes two full pages and a part of a third
	private static final int SUBSCRIBERS = 250;
	private static final String DOMAIN = "@daily-mailing.example.test";
	private static final String PLAN = "daily-mailing-made-up";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@MockBean
	private MailService mailService;

	@BeforeEach
	void storeMadeUpSubscribers() {
		// The job marks everyone it finds as mailed, which would be wrong for a real subscriber
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class),
			"run this against a throwaway database: it already holds subscribers");

		jdbc.update("INSERT INTO leetcode.study_plans (slug, name) VALUES (?, 'Made up')", PLAN);
		// Two problems, so a subscriber reached twice is mailed twice
		jdbc.update("INSERT INTO leetcode.problems (question_id, title, slug) VALUES " +
			"(-11, 'Made up one', 'daily-mailing-one'), (-12, 'Made up two', 'daily-mailing-two')");
		jdbc.update("INSERT INTO leetcode.study_plan_problems (study_plan_id, problem_id) " +
			"SELECT s.id, p.id FROM leetcode.study_plans s, leetcode.problems p " +
			"WHERE s.slug = ? AND p.question_id IN (-11, -12)", PLAN);
		jdbc.update("INSERT INTO users (email, timezone, is_subscribed, unsubscribe_token, unsubscribe_token_expires_at) " +
			"SELECT n || ?, 'UTC', true, 'made-up-' || n, LOCALTIMESTAMP + INTERVAL '3 days' " +
			"FROM generate_series(1, ?) n", DOMAIN, SUBSCRIBERS);
		jdbc.update("INSERT INTO user_study_plans (user_id, study_plan_id) " +
			"SELECT u.id, s.id FROM users u, leetcode.study_plans s WHERE s.slug = ?", PLAN);
	}

	@AfterEach
	void removeMadeUpRows() {
		jdbc.update("DELETE FROM users WHERE email LIKE '%' || ?", DOMAIN);
		jdbc.update("DELETE FROM leetcode.study_plan_problems WHERE study_plan_id IN " +
			"(SELECT id FROM leetcode.study_plans WHERE slug = ?)", PLAN);
		jdbc.update("DELETE FROM leetcode.problems WHERE question_id IN (-11, -12)");
		jdbc.update("DELETE FROM leetcode.study_plans WHERE slug = ?", PLAN);
	}

	@Test
	void mailsEverySubscriberOnce() throws Exception {
		mockMvc.perform(get("/api/v1/jobs/cron/run/send_daily_coding_problems")
				.header("Authorization", "Bearer made-up-secret"))
			.andExpect(status().isOk());

		ArgumentCaptor<Email> sent = ArgumentCaptor.forClass(Email.class);
		verify(mailService, atLeastOnce()).sendEmail(sent.capture());
		List<String> subscribers = IntStream.rangeClosed(1, SUBSCRIBERS).mapToObj(n -> n + DOMAIN).toList();
		assertThat(sent.getAllValues()).extracting(Email::getTo).containsExactlyInAnyOrderElementsOf(subscribers);
	}
}
