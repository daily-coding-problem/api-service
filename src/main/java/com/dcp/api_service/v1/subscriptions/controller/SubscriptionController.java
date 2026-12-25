package com.dcp.api_service.v1.subscriptions.controller;

import com.dcp.api_service.v1.subscriptions.service.SubscriptionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/subscriptions")
public class SubscriptionController {
	private static final Logger logger = LoggerFactory.getLogger(SubscriptionController.class);

	// A mail scanner opens every link it sees, so a visit only shows this page and the button does the work.
	// The form has no action, which posts back to the address opened, token included, without echoing it
	private static final String CONFIRM_PAGE = """
		<!doctype html>
		<html lang="en">
		<head>
		<meta charset="utf-8">
		<meta name="viewport" content="width=device-width, initial-scale=1">
		<title>Unsubscribe - Daily Coding Problem</title>
		<style>
		body { font-family: system-ui, sans-serif; max-width: 28rem; margin: 4rem auto; padding: 0 1rem; }
		button { font: inherit; padding: .6rem 1.2rem; cursor: pointer; }
		</style>
		</head>
		<body>
		<h1>Unsubscribe from Daily Coding Problem?</h1>
		<p>You will stop receiving the daily problem emails.</p>
		<form method="post">
		<button type="submit">Unsubscribe</button>
		</form>
		</body>
		</html>
		""";

	private final SubscriptionService subscriptionService;

	public SubscriptionController(SubscriptionService subscriptionService) {
		this.subscriptionService = subscriptionService;
	}

	@PostMapping("/subscribe")
	public ResponseEntity<String> subscribeUser(@RequestBody SubscribeRequest request) {
		if (request.email() == null || request.email().isBlank()) {
			return handleUnreadableRequest();
		}

		// Every outcome answers alike: any difference tells a stranger whether an address is on the list
		try {
			subscriptionService.register(request.email(), request.timezone());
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

	@GetMapping(value = "/unsubscribe", produces = MediaType.TEXT_HTML_VALUE)
	public String confirmUnsubscribe() {
		return CONFIRM_PAGE;
	}

	@PostMapping("/unsubscribe")
	public ResponseEntity<String> unsubscribeUser(@RequestParam String token) {
		if (!subscriptionService.unsubscribe(token)) {
			return ResponseEntity.badRequest().body("Invalid or expired unsubscribe token.");
		}

		return ResponseEntity.ok("Successfully unsubscribed.");
	}
}
