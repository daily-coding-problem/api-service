package com.dcp.api_service.v1.subscriptions.service;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

// Storing a new address takes about twice as long as refusing a known one, so a caller that waited for it could
// tell the two apart by the clock
@Component
public class SignUpQueue {
	// Bounded, because sign-ups can arrive faster than one thread stores them
	static final int CAPACITY = 1000;

	// Docker kills a container 10 seconds after asking it to stop
	private static final int STOP_WAIT_SECONDS = 8;

	private static final Logger logger = LoggerFactory.getLogger(SignUpQueue.class);

	private final SubscriptionService subscriptionService;

	// One thread, so sign-ups never hold more than one of the database connections visitors' reads need
	private final ThreadPoolExecutor worker =
		new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>(CAPACITY));

	public SignUpQueue(SubscriptionService subscriptionService) {
		this.subscriptionService = subscriptionService;
	}

	// Returns before anything is stored, and says nothing about whether it will be
	public void add(String email, String timezone) {
		try {
			worker.execute(() -> store(email, timezone));
		} catch (RejectedExecutionException e) {
			// Storing it on the caller's thread instead would bring the difference in time back
			logger.warn("Subscribe dropped: the queue is full or the service is stopping");
		}
	}

	private void store(String email, String timezone) {
		try {
			subscriptionService.register(email, timezone);
		} catch (RuntimeException e) {
			// The type only, because a database message can quote the address
			logger.warn("Subscribe did not complete: {}", e.getClass().getName());
		}
	}

	// Spring calls this before it closes the database connections, because this bean depends on them
	@PreDestroy
	void storeWhatIsWaiting() throws InterruptedException {
		worker.shutdown();

		if (!worker.awaitTermination(STOP_WAIT_SECONDS, TimeUnit.SECONDS)) {
			logger.warn("Stopped with {} sign-ups still waiting", worker.getQueue().size());
		}
	}
}
