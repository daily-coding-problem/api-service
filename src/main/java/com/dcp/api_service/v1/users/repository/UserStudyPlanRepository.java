package com.dcp.api_service.v1.users.repository;

import com.dcp.api_service.v1.users.entities.UserStudyPlan;
import com.dcp.api_service.v1.users.entities.UserStudyPlanId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface UserStudyPlanRepository extends JpaRepository<UserStudyPlan, UserStudyPlanId> {
	List<UserStudyPlan> findByUserId(Long userId);
	void deleteUserStudyPlanByUserId(Long userId);
}
