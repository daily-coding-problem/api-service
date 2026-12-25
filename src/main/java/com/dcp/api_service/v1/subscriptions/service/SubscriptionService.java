package com.dcp.api_service.v1.subscriptions.service;

import com.dcp.api_service.utilities.TokenUtil;
import com.dcp.api_service.v1.leetcode.entities.StudyPlan;
import com.dcp.api_service.v1.leetcode.repository.StudyPlanRepository;
import com.dcp.api_service.v1.users.entities.User;
import com.dcp.api_service.v1.users.entities.UserStudyPlan;
import com.dcp.api_service.v1.users.entities.UserSubscription;
import com.dcp.api_service.v1.users.repository.UserStudyPlanRepository;
import com.dcp.api_service.v1.users.repository.UserSubscriptionRepository;
import com.dcp.api_service.v1.users.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;

@Service
public class SubscriptionService {
	private static final String DEFAULT_PLAN_SLUG = "leetcode-75";

	private final StudyPlanRepository studyPlanRepository;

	private final UserStudyPlanRepository userStudyPlanRepository;

	private final UserSubscriptionRepository userSubscriptionRepository;

	private final UserService userService;

	public SubscriptionService(StudyPlanRepository studyPlanRepository, UserStudyPlanRepository userStudyPlanRepository,
	                           UserSubscriptionRepository userSubscriptionRepository, UserService userService) {
		this.studyPlanRepository = studyPlanRepository;
		this.userStudyPlanRepository = userStudyPlanRepository;
		this.userSubscriptionRepository = userSubscriptionRepository;
		this.userService = userService;
	}

	// One transaction: a part-stored address would be refused as already known on every retry
	@Transactional
	public void register(String email, String timezone) {
		Timestamp now = Timestamp.valueOf(LocalDateTime.now());

		// Built here from these two values only, so no caller can name an existing record or set its state
		User user = new User();
		user.setEmail(email);
		user.setTimezone(timezone);
		user.setCreatedAt(now);
		user.setSubscribed(true);
		user.setUnsubscribeToken(TokenUtil.generateSecureToken());
		user.setUnsubscribeTokenExpiresAt(Timestamp.valueOf(LocalDateTime.now().plusDays(7)));
		User savedUser = userService.saveUser(user);

		StudyPlan defaultPlan = defaultPlan();

		// Create and save the user subscription
		UserSubscription userSubscription = new UserSubscription();
		userSubscription.setUser(savedUser);
		userSubscription.setStudyPlanId(defaultPlan.getId());
		userSubscription.setSubscribedAt(now);
		userSubscriptionRepository.save(userSubscription);

		// Create and save the user study plan
		UserStudyPlan userStudyPlan = new UserStudyPlan();
		userStudyPlan.setUser(savedUser);
		userStudyPlan.setStudyPlanId(defaultPlan.getId());
		userStudyPlan.setStartedAt(now);
		userStudyPlanRepository.save(userStudyPlan);
	}

	// False when the token matches nobody or has expired
	@Transactional
	public boolean unsubscribe(String token) {
		User user = userService.findUserByUnsubscribeToken(token);

		if (user == null || user.getUnsubscribeTokenExpiresAt().before(Timestamp.valueOf(LocalDateTime.now()))) {
			return false;
		}

		// Deactivate and anonymize user
		// This is done so that the user's data is not completely deleted from the system
		// This is useful for analytics and reporting purposes
		// Also, as part of GDPR compliance, the user's data is anonymized
		userService.deactivateAndAnonymizeUser(user);
		return true;
	}

	// The committed schemas create no study plans. leetcode-scraper's upsert on the slug fills this one in later
	private StudyPlan defaultPlan() {
		StudyPlan plan = studyPlanRepository.findBySlug(DEFAULT_PLAN_SLUG);

		if (plan != null) {
			return plan;
		}

		studyPlanRepository.insertIfAbsent(DEFAULT_PLAN_SLUG, "LeetCode 75");
		return studyPlanRepository.findBySlug(DEFAULT_PLAN_SLUG);
	}
}
