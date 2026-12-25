package com.dcp.api_service.jobs;

import com.dcp.api_service.v1.mail.service.MailService;
import com.dcp.api_service.v1.users.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.ApplicationContext;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

import java.sql.Timestamp;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;

// Intent: the bug this fixes - a job disabled in cron_jobs while it was running was enabled again when the run ended.
// Needs a database made from schema.sql, given by the DB_* variables.
@SpringBootTest
// The test profile skips the security rules, and the test command passes it as a system property
@TestPropertySource(properties = {"spring.profiles.active=", "DCP_SERVICE_TOKEN=made-up-secret"})
class PausedDuringARunTest {

	@Autowired
	private ApplicationContext context;

	@Autowired
	private JdbcTemplate jdbc;

	// Every job reads or deletes subscribers through this, so a call to it is a moment in the middle of a run
	@SpyBean
	private UserRepository userRepository;

	@MockBean
	private MailService mailService;

	private String running;
	private boolean paused;

	@BeforeEach
	void pauseTheJobInTheMiddleOfItsRun() {
		// The jobs change everyone they find, which would be wrong for a real subscriber
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class),
			"run this against a throwaway database: it already holds subscribers");

		// A Spring Data repository is an interface, so callRealMethod has nothing to call; the spy's own answer does
		Answer<?> stored = mockingDetails(userRepository).getMockCreationSettings().getDefaultAnswer();
		Answer<?> pauseFirst = call -> {
			paused |= jdbc.update("UPDATE cron_jobs SET enabled = false WHERE name = ? AND enabled", running) == 1;
			return stored.answer(call);
		};
		doAnswer(pauseFirst).when(userRepository).findAll(any(Pageable.class));
		doAnswer(pauseFirst).when(userRepository).findUsersWithExpiredTokens(any(), any(), any());
		doAnswer(pauseFirst).when(userRepository).deleteAnonymizedBefore(any());
	}

	@AfterEach
	void disableTheJob() {
		jdbc.update("UPDATE cron_jobs SET enabled = false WHERE name = ?", running); // as schema.sql leaves it
	}

	@ParameterizedTest
	@CsvSource({
		"Send Daily Coding Problems, com.dcp.api_service.jobs.EmailJobHandler",
		"Handle Expired Tokens, com.dcp.api_service.jobs.TokenHandler",
		"Anonymize User Data Clean Up, com.dcp.api_service.jobs.AnonymizedUserCleanupHandler"
	})
	void staysDisabledWhenTheRunEndsAndTheRunIsStillRecorded(String name, Class<? extends JobHandler> handler) {
		running = name;
		jdbc.update("UPDATE cron_jobs SET enabled = true, last_run_at = NULL, next_run_at = NULL WHERE name = ?", name);

		context.getBean(handler).execute();

		assertThat(paused).as("the job was disabled during the run").isTrue();
		Map<String, Object> row = jdbc.queryForMap("SELECT enabled, last_run_at, next_run_at FROM cron_jobs WHERE name = ?", name);
		assertEquals(false, row.get("enabled"));
		assertThat((Timestamp) row.get("last_run_at")).isNotNull().isBefore((Timestamp) row.get("next_run_at"));
	}
}
