package com.dcp.api_service.jobs;

import com.dcp.api_service.service.BatchProcessingService;
import com.dcp.api_service.v1.users.entities.User;
import com.dcp.api_service.v1.users.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Intent: one run of the token renewal and one of the anonymized clean-up each handle every matching subscriber,
// and the clean-up deletes the whole record of anyone anonymized more than 30 days ago, and nobody else's.
// Needs a database made from schema.sql, given by the DB_* variables; every record here is made up.
@SpringBootTest
@AutoConfigureMockMvc
// The test profile skips the security rules, and the test command passes it as a system property
@TestPropertySource(properties = {"spring.profiles.active=", "DCP_SERVICE_TOKEN=made-up-secret"})
class PagedJobsTest {

	// The token renewal reads pages of 100, so this makes two full pages and a part of a third
	private static final int SUBSCRIBERS = 250;
	private static final int MADE_UP_QUESTION = -1;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private UserRepository userRepository;

	@Autowired
	private BatchProcessingService batchProcessingService;

	private boolean startedEmpty;

	@BeforeEach
	void refuseADatabaseInUse() {
		// The jobs change everyone they find, which would be wrong for a real subscriber
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class),
			"run this against a throwaway database: it already holds subscribers");
		startedEmpty = true;
	}

	@AfterEach
	void removeMadeUpSubscribers() {
		// JUnit comes here even when the check above fails, and then the subscribers are not this test's to delete
		if (!startedEmpty) {
			return;
		}

		jdbc.update("DELETE FROM users");
		jdbc.update("DELETE FROM leetcode.problems WHERE question_id = ?", MADE_UP_QUESTION);
	}

	@Test
	void renewsEveryExpiredToken() throws Exception {
		jdbc.update("INSERT INTO users (email, timezone, is_subscribed, unsubscribe_token, " +
			"unsubscribe_token_expires_at) SELECT n || '@paged-jobs.example.test', 'UTC', true, 'made-up-' || n, " +
			"LOCALTIMESTAMP - INTERVAL '1 day' FROM generate_series(1, ?) n", SUBSCRIBERS);

		run("generate_unsubscribe_token");

		assertEquals(SUBSCRIBERS, jdbc.queryForObject("SELECT COUNT(*) FROM users " +
			"WHERE unsubscribe_token NOT LIKE 'made-up-%' AND unsubscribe_token_expires_at > LOCALTIMESTAMP + INTERVAL '60 days'", Integer.class));
	}

	@Test
	void deletesEveryRecordAnonymizedOver30DaysAgoAndNoOther() throws Exception {
		storeAnonymized(SUBSCRIBERS, 31);
		List<Long> kept = new ArrayList<>(storeAnonymized(1, 29));
		kept.addAll(jdbc.queryForList("INSERT INTO users (email, timezone, is_subscribed) " +
			"VALUES ('subscribed@paged-jobs.example.test', 'UTC', true) RETURNING id", Long.class));
		jdbc.update("INSERT INTO leetcode.problems (question_id, title, slug) VALUES (?, 'Made Up', 'made-up')", MADE_UP_QUESTION);
		jdbc.update("INSERT INTO user_seen_problems (user_id, problem_id, status) SELECT u.id, p.id, 'PROBLEM_SENT' " +
			"FROM users u, leetcode.problems p WHERE p.question_id = ?", MADE_UP_QUESTION);

		run("anonymize_user_data_cleanup");

		assertEquals(kept, jdbc.queryForList("SELECT id FROM users ORDER BY id", Long.class));
		assertEquals(kept, jdbc.queryForList("SELECT user_id FROM user_seen_problems ORDER BY user_id", Long.class));
	}

	// The daily mailing reads anonymized records too, and saves its copy of each when its batch ends
	@Test
	void aBatchThatStartedEarlierDoesNotPutADeletedRecordBack() throws Exception {
		User loadedBefore = userRepository.findById(storeAnonymized(1, 31).getFirst()).orElseThrow();

		run("anonymize_user_data_cleanup");
		batchProcessingService.processBatch(new PageImpl<>(List.of(loadedBefore)), user -> {
		});

		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class));
	}

	private List<Long> storeAnonymized(int records, int daysAgo) {
		return jdbc.queryForList("INSERT INTO users (email, timezone, is_anonymized, unsubscribed_at, anonymized_at) " +
			"SELECT 'anonymized-' || gen_random_uuid() || '@example.com', 'UTC', true, day, day FROM generate_series(1, ?), " +
			"(SELECT LOCALTIMESTAMP - make_interval(days => ?) AS day) d RETURNING id", Long.class, records, daysAgo);
	}

	private void run(String job) throws Exception {
		mockMvc.perform(get("/api/v1/jobs/cron/run/" + job).header("Authorization", "Bearer made-up-secret"))
			.andExpect(status().isOk());
	}
}
