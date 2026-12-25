package com.dcp.api_service.v1.users.service;

import com.dcp.api_service.v1.users.entities.User;
import com.dcp.api_service.v1.users.repository.UserRepository;
import com.dcp.api_service.v1.users.repository.UserStudyPlanRepository;
import com.dcp.api_service.v1.users.repository.UserSubscriptionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class UserService {

	private final UserRepository userRepository;
	private final UserSubscriptionRepository userSubscriptionRepository;
	private final UserStudyPlanRepository userStudyPlanRepository;

	public UserService(UserRepository userRepository, UserSubscriptionRepository userSubscriptionRepository,
	                   UserStudyPlanRepository userStudyPlanRepository) {
		this.userRepository = userRepository;
		this.userSubscriptionRepository = userSubscriptionRepository;
		this.userStudyPlanRepository = userStudyPlanRepository;
	}

	public User getUserByEmail(String email) {
		return userRepository.findByEmail(email);
	}

	public User saveUser(User user) {
		return userRepository.save(user);
	}

	// Null when the address is already stored
	@Transactional
	public User addSubscriber(String email, String timezone, Timestamp createdAt, String token, Timestamp tokenExpiresAt) {
		if (userRepository.insertSubscriberIfAbsent(email, timezone, createdAt, token, tokenExpiresAt) == 0) {
			return null;
		}

		return userRepository.findByEmail(email);
	}

	public Page<User> getAllPremiumUsers(int page, int size) {
		PageRequest pageRequest = PageRequest.of(page, size);
		return userRepository.findByPremiumIs(true, pageRequest);
	}

	public Page<User> getAllUsers(int page, int size) {
		PageRequest pageRequest = PageRequest.of(page, size);
		return userRepository.findAll(pageRequest);
	}

	public List<User> getUsersById(List<Long> ids) {
		return userRepository.findAllById(ids);
	}

	public User deleteUser(User user) {
		userRepository.delete(user);
		return user;
	}

	public User findUserByUnsubscribeToken(String token) {
		return userRepository.findByUnsubscribeToken(token);
	}

	@Transactional
	public User deactivateAndAnonymizeUser(User user) {
		// Deactivate user
		user.setSubscribed(false);
		user.setUnsubscribedAt(Timestamp.valueOf(LocalDateTime.now()));

		// Anonymize user
		user.setEmail("anonymized-" + UUID.randomUUID() + "@example.com");
		user.setTimezone("UTC");
		user.setPremium(false);
		user.setUnsubscribeToken(null);
		user.setUnsubscribeTokenExpiresAt(null);
		// Through the repositories: Hibernate rejects a new list in place of an orphan-removing collection
		userStudyPlanRepository.deleteUserStudyPlanByUserId(user.getId());
		userSubscriptionRepository.deleteUserSubscriptionByUserId(user.getId());

		// Mark the user as anonymized and set the timestamp
		user.setAnonymized(true);
		user.setAnonymizedAt(Timestamp.valueOf(LocalDateTime.now()));

		return userRepository.save(user);
	}
}
