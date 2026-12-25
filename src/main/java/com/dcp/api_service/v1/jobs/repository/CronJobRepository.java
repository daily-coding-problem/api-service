package com.dcp.api_service.v1.jobs.repository;

import com.dcp.api_service.v1.jobs.entities.CronJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;

@Repository
public interface CronJobRepository extends JpaRepository<CronJob, Long> {
	CronJob findByName(String name);

	// These two write one column each. A job reads its row before a run that can take hours, so saving that copy
	// afterwards would undo whatever was changed meanwhile, such as enabled set to false
	@Modifying
	@Transactional
	@Query("UPDATE CronJob job SET job.lastRunAt = :lastRunAt WHERE job.id = :id")
	void updateLastRunAt(Long id, Timestamp lastRunAt);

	@Modifying
	@Transactional
	@Query("UPDATE CronJob job SET job.nextRunAt = :nextRunAt WHERE job.id = :id")
	void updateNextRunAt(Long id, Timestamp nextRunAt);
}
