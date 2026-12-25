package com.dcp.api_service.jobs;

import com.dcp.api_service.service.BatchProcessingService;
import com.dcp.api_service.service.UnconfirmedEmail;
import com.dcp.api_service.service.UserProblemService;
import com.dcp.api_service.v1.users.service.UserService;
import org.slf4j.Logger;
import org.springframework.data.domain.PageImpl;
import org.springframework.stereotype.Component;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Scheduled;

import com.dcp.api_service.v1.jobs.entities.CronJob;
import com.dcp.api_service.v1.jobs.service.CronJobService;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;


@Component
public class EmailJobHandler implements JobHandler {

	private static final int BATCH_SIZE = 100;

	// Hours after a run began. Resend delivers a repeat of an email it accepted as a second copy once 24 hours have
	// passed, so the last round leaves time for a slow one. The rounds end there because an email that is refused for
	// a lasting reason, such as an unverified sender, answers with the same error as one whose answer was lost
	private static final List<Integer> ASK_AGAIN_AFTER_HOURS = List.of(1, 3, 7, 15);

	private final UserService userService;
	private final UserProblemService userProblemService;
	private final CronJobService cronJobService;
	private final BatchProcessingService batchProcessingService;
	private final TaskScheduler taskScheduler;

	private static final Logger logger = LoggerFactory.getLogger(EmailJobHandler.class);

	public EmailJobHandler(UserService userService, UserProblemService userProblemService, CronJobService cronJobService, BatchProcessingService batchProcessingService, TaskScheduler taskScheduler) {
		this.userService = userService;
		this.userProblemService = userProblemService;
		this.cronJobService = cronJobService;
		this.batchProcessingService = batchProcessingService;
		this.taskScheduler = taskScheduler;
	}

	@Scheduled(cron = "#{@cronJobService.getCronJobByName('Send Daily Coding Problems').getSchedule()}")
	public void execute() {
		CronJob cronJob = cronJobService.getCronJobByName("Send Daily Coding Problems");

		if (cronJob != null && Boolean.TRUE.equals(cronJob.getEnabled())) {
			logger.info("Cron job '{}' is enabled. Executing.", cronJob.getName());

			// Execute the actual job logic (email sending)
			processDailyEmailJob(this::isEnabled);

			// Update cron job run timestamps
			cronJobService.updateLastRunAt(cronJob);
			cronJobService.updateNextRunAt(cronJob);
		} else {
			assert cronJob != null;
			logger.info("Cron job '{}' is disabled. Skipping execution.", cronJob.getName());
		}
	}

	// Started by hand, which works while the job is disabled, so its rounds do too
	public void processDailyEmailJob() {
		processDailyEmailJob(() -> true);
	}

	private boolean isEnabled() {
		return Boolean.TRUE.equals(cronJobService.getCronJobByName("Send Daily Coding Problems").getEnabled());
	}

	private void processDailyEmailJob(BooleanSupplier mayAskAgain) {
		Instant startedAt = Instant.now();
		Map<Long, UnconfirmedEmail> unconfirmed = new ConcurrentHashMap<>();
		int page = 0;

		try {
			while (true) {
				var userPage = userService.getAllUsers(page, BATCH_SIZE);

				if (userPage.isEmpty()) {
					logger.info("No more users found. Exiting.");
					break;
				}

				logger.info("Processing page {} with {} users.", page, userPage.getNumberOfElements());

				// Process the current batch using the batch processing service with multithreading
				batchProcessingService.processBatch(userPage, user -> {
					logger.info("Processing daily coding problem for user: {}", user.getEmail());
					userProblemService.processUserProblem(user, unconfirmed);  // Send daily coding problem email
				});

				if (!userPage.hasNext()) break;
				page++;
			}
		} catch (Exception e) {
			logger.error("An error occurred while processing the daily email job.", e);
		}

		logger.info("Finished processing daily emails.");
		askAgainLater(startedAt, unconfirmed, mayAskAgain, 0);
	}

	private void askAgainLater(Instant startedAt, Map<Long, UnconfirmedEmail> unconfirmed, BooleanSupplier mayAskAgain, int round) {
		if (unconfirmed.isEmpty()) {
			return;
		}

		if (round == ASK_AGAIN_AFTER_HOURS.size()) {
			logger.error("{} daily emails are still unconfirmed. The next daily run asks for them again.", unconfirmed.size());
			return;
		}

		Instant at = startedAt.plus(ASK_AGAIN_AFTER_HOURS.get(round), ChronoUnit.HOURS);
		logger.warn("{} daily emails are unconfirmed. Asking for them again at {}.", unconfirmed.size(), at);

		taskScheduler.schedule(() -> {
			askAgain(unconfirmed, mayAskAgain);
			askAgainLater(startedAt, unconfirmed, mayAskAgain, round + 1);
		}, at);
	}

	private void askAgain(Map<Long, UnconfirmedEmail> unconfirmed, BooleanSupplier mayAskAgain) {
		List<Long> userIds = List.copyOf(unconfirmed.keySet());

		try {
			if (!mayAskAgain.getAsBoolean()) {
				logger.info("The daily job is disabled. Skipping a round for {} unconfirmed emails.", userIds.size());
				return;
			}

			for (int from = 0; from < userIds.size(); from += BATCH_SIZE) {
				var users = userService.getUsersById(userIds.subList(from, Math.min(from + BATCH_SIZE, userIds.size())));
				batchProcessingService.processBatch(new PageImpl<>(users), user -> userProblemService.askAgain(user, unconfirmed));
			}
		} catch (Exception e) {
			logger.error("An error occurred while asking again for unconfirmed daily emails.", e);
		}
	}
}

