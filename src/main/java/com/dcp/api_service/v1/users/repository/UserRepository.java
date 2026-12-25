package com.dcp.api_service.v1.users.repository;

import com.dcp.api_service.v1.users.entities.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {
	User findByEmail(String email);
	Page<User> findByPremiumIs(boolean isPremium, Pageable pageable);
	User findByUnsubscribeToken(String token);

	@Query("SELECT COUNT(user) > 0 FROM User user WHERE user.id = :id AND user.isAnonymized = true")
	boolean isStoredAsAnonymized(Long id);

	// Skips a stored address instead of failing on it: PostgreSQL writes the address of a refused insert to its own
	// log, where it outlives an unsubscribe. A look-up first would still fail when two sign-ups arrive at once
	@Modifying
	@Transactional
	@Query("INSERT INTO User (email, timezone, createdAt, isSubscribed, isPremium, isAnonymized, isProcessing, " +
		"unsubscribeToken, unsubscribeTokenExpiresAt) " +
		"VALUES (:email, :timezone, :createdAt, true, false, false, false, :token, :tokenExpiresAt) " +
		"ON CONFLICT (email) DO NOTHING")
	int insertSubscriberIfAbsent(String email, String timezone, Timestamp createdAt, String token, Timestamp tokenExpiresAt);

	// Updates nothing for someone who has unsubscribed, whatever the caller's copy of them says
	@Modifying
	@Transactional
	@Query("UPDATE User user SET user.unsubscribeToken = :token, user.unsubscribeTokenExpiresAt = :expiresAt " +
		"WHERE user.id = :id AND user.isAnonymized = false")
	int updateUnsubscribeToken(Long id, String token, Timestamp expiresAt);

	// Ordered, because the daily mailing updates each page's rows before it reads the next: PostgreSQL returns
	// updated rows in a new place, so without an order later pages repeat some subscribers and miss others
	@NonNull
	@Query("SELECT user FROM User user WHERE user.isProcessing = false ORDER BY user.id")
	Page<User> findAll(@NonNull Pageable pageable);

	// Reads on from the last id handled, not by page number: a handled subscriber stops matching, so
	// page 1 of those still left would start 100 subscribers too far in. Ask for page 0 each time.
	@Query("SELECT user FROM User user WHERE user.unsubscribeTokenExpiresAt < :now AND user.isProcessing = false " +
		"AND user.id > :lastId ORDER BY user.id")
	Page<User> findUsersWithExpiredTokens(LocalDateTime now, Long lastId, Pageable pageable);

	// Whatever isProcessing says: a service stopped mid-batch leaves it set, which would keep the record for good.
	// The tables that point at a user delete their rows with it (ON DELETE CASCADE in schema.sql).
	@Modifying
	@Transactional
	@Query("DELETE FROM User user WHERE user.isAnonymized = true AND user.anonymizedAt < :threshold")
	int deleteAnonymizedBefore(LocalDateTime threshold);
}
