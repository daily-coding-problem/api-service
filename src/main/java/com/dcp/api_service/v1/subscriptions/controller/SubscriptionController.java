package com.dcp.api_service.v1.subscriptions.controller;

import com.dcp.api_service.v1.subscriptions.service.SubscriptionService;
import com.dcp.api_service.v1.users.entities.User;
import com.dcp.api_service.v1.users.exceptions.UserNotFoundException;
import com.dcp.api_service.v1.users.service.UserService;
import com.dcp.api_service.utilities.TokenUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/v1/subscriptions")
public class SubscriptionController {
	private static final Logger logger = LoggerFactory.getLogger(SubscriptionController.class);

	private final UserService userService;
	private final SubscriptionService subscriptionService;

	public SubscriptionController(UserService userService, SubscriptionService subscriptionService) {
		this.userService = userService;
		this.subscriptionService = subscriptionService;
	}

	@PostMapping("/subscribe")
	public ResponseEntity<String> subscribeUser(@RequestBody @Validated User user) {
		// Every outcome answers alike: any difference tells a stranger whether an address is on the list
		try {
			register(user);
		} catch (RuntimeException e) {
			// The type only, because a database message can quote the address
			logger.warn("Subscribe did not complete: {}", e.getClass().getName());
		}

		return ResponseEntity.status(HttpStatus.ACCEPTED).body("Subscription request received.");
	}

	// Here rather than in the global advices, which put the exception text in the answer
	@ExceptionHandler({HttpMessageNotReadableException.class, HttpMediaTypeNotSupportedException.class})
	public ResponseEntity<String> handleUnreadableRequest() {
		return ResponseEntity.badRequest().body("Invalid subscription request.");
	}

	private void register(User user) {
		// Only what a visitor may choose: an id would overwrite that subscriber, and other fields grant premium
		User newUser = new User();
		newUser.setEmail(user.getEmail());
		newUser.setTimezone(user.getTimezone());
		newUser.setCreatedAt(Timestamp.valueOf(LocalDateTime.now()));
		User savedUser = userService.saveUser(newUser);

		if (savedUser == null) {
			throw new UserNotFoundException("User could not be saved.");
		}

		// Generate a secure unsubscribe token and store it
		String unsubscribeToken = TokenUtil.generateSecureToken();
		savedUser.setUnsubscribeToken(unsubscribeToken);
		savedUser.setUnsubscribeTokenExpiresAt(Timestamp.valueOf(LocalDateTime.now().plusDays(7))); // Token valid for 7 days
		userService.saveUser(savedUser); // Save token to user record

		// Subscribe user to default plan
		subscriptionService.subscribeUserToDefaultPlan(savedUser);
	}

	@PostMapping("/unsubscribe")
	public ResponseEntity<?> unsubscribeUser(@RequestParam String token) {
		// Find user by token
		User user = userService.findUserByUnsubscribeToken(token);

		if (user == null || user.getUnsubscribeTokenExpiresAt().before(Timestamp.valueOf(LocalDateTime.now()))) {
			return ResponseEntity.badRequest().body("Invalid or expired unsubscribe token.");
		}

		// Deactivate and anonymize user
		// This is done so that the user's data is not completely deleted from the system
		// This is useful for analytics and reporting purposes
		// Also, as part of GDPR compliance, the user's data is anonymized
		User deletedUser = userService.deactivateAndAnonymizeUser(user);

		if (deletedUser == null) {
			throw new UserNotFoundException("User could not be deleted.");
		}

		return ResponseEntity.ok("Successfully unsubscribed.");
	}
}
