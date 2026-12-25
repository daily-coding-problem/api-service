package com.dcp.api_service.jobs;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Intent: one run of the token renewal and one of the anonymized clean-up each handle every matching subscriber.
// Needs a database made from schema.sql, given by the DB_* variables; every record here is made up.
@SpringBootTest
@AutoConfigureMockMvc
// The test profile skips the security rules, and the test command passes it as a system property
@TestPropertySource(properties = {"spring.profiles.active=", "DCP_SERVICE_TOKEN=made-up-secret"})
class PagedJobsTest {

	// The jobs read pages of 100, so this makes two full pages and a part of a third
	private static final int SUBSCRIBERS = 250;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	private List<Long> stored = List.of();

	@BeforeEach
	void refuseADatabaseInUse() {
		// The jobs change everyone they find, which would be wrong for a real subscriber
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class),
			"run this against a throwaway database: it already holds subscribers");
	}

	@AfterEach
	void removeMadeUpSubscribers() {
		// By id, because the clean-up replaces the addresses
		stored.forEach(id -> jdbc.update("DELETE FROM users WHERE id = ?", id));
	}

	@Test
	void renewsEveryExpiredToken() throws Exception {
		stored = jdbc.queryForList("INSERT INTO users (email, timezone, is_subscribed, unsubscribe_token, " +
			"unsubscribe_token_expires_at) SELECT n || '@paged-jobs.example.test', 'UTC', true, 'made-up-' || n, " +
			"LOCALTIMESTAMP - INTERVAL '1 day' FROM generate_series(1, ?) n RETURNING id", Long.class, SUBSCRIBERS);

		run("generate_unsubscribe_token");

		assertEquals(SUBSCRIBERS, jdbc.queryForObject("SELECT COUNT(*) FROM users " +
			"WHERE unsubscribe_token NOT LIKE 'made-up-%' AND unsubscribe_token_expires_at > LOCALTIMESTAMP", Integer.class));
	}

	@Test
	void cleansUpEveryOldAnonymizedRecord() throws Exception {
		stored = jdbc.queryForList("INSERT INTO users (email, timezone, is_anonymized, anonymized_at) " +
			"SELECT n || '@paged-jobs.example.test', 'UTC', true, LOCALTIMESTAMP - INTERVAL '31 days' " +
			"FROM generate_series(1, ?) n RETURNING id", Long.class, SUBSCRIBERS);

		run("anonymize_user_data_cleanup");

		assertEquals(SUBSCRIBERS, jdbc.queryForObject("SELECT COUNT(*) FROM users " +
			"WHERE email NOT LIKE '%@paged-jobs.example.test' AND anonymized_at > LOCALTIMESTAMP - INTERVAL '30 days'", Integer.class));
	}

	private void run(String job) throws Exception {
		mockMvc.perform(get("/api/v1/jobs/cron/run/" + job).header("Authorization", "Bearer made-up-secret"))
			.andExpect(status().isOk());
	}
}
