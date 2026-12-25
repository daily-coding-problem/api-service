package com.dcp.api_service.jobs;

import com.dcp.api_service.v1.jobs.entities.CronJob;
import com.dcp.api_service.v1.jobs.service.CronJobService;
import com.dcp.api_service.v1.users.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

@Component
public class AnonymizedUserCleanupHandler implements JobHandler {

	private static final int RETENTION_DAYS = 30;

	private final CronJobService cronJobService;
	private final UserRepository userRepository;

	private final Logger logger = LoggerFactory.getLogger(AnonymizedUserCleanupHandler.class);

	public AnonymizedUserCleanupHandler(CronJobService cronJobService, UserRepository userRepository) {
		this.cronJobService = cronJobService;
		this.userRepository = userRepository;
	}

	@Override
	@Scheduled(cron = "#{@cronJobService.getCronJobByName('Anonymize User Data Clean Up').getSchedule()}")
	public void execute() {
		CronJob cronJob = cronJobService.getCronJobByName("Anonymize User Data Clean Up");

		if (cronJob != null && Boolean.TRUE.equals(cronJob.getEnabled())) {
			logger.info("Cron job '{}' is enabled. Executing.", cronJob.getName());

			cleanUpAnonymizedUserData();

			cronJobService.updateLastRunAt(cronJob);
			cronJobService.updateNextRunAt(cronJob);
		} else {
			assert cronJob != null;
			logger.info("Cron job '{}' is disabled. Skipping execution.", cronJob.getName());
		}
	}

	public void cleanUpAnonymizedUserData() {
		logger.info("Starting the cleanup job for anonymized users.");

		int deleted = userRepository.deleteAnonymizedBefore(LocalDateTime.now().minusDays(RETENTION_DAYS));

		logger.info("Deleted {} users anonymized more than {} days ago.", deleted, RETENTION_DAYS);
	}
}
