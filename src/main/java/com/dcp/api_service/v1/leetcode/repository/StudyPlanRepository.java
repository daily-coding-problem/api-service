package com.dcp.api_service.v1.leetcode.repository;

import com.dcp.api_service.v1.leetcode.entities.StudyPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

@Repository
public interface StudyPlanRepository extends JpaRepository<StudyPlan, Long> {
	StudyPlan findBySlug(String slug);

	// Leaves a plan that is already there alone, including one another sign-up is adding right now
	@Modifying
	@Query(value = "INSERT INTO leetcode.study_plans (slug, name) VALUES (:slug, :name) ON CONFLICT (slug) DO NOTHING",
		nativeQuery = true)
	void insertIfAbsent(String slug, String name);
}
