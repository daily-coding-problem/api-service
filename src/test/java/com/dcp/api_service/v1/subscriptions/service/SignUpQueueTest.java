package com.dcp.api_service.v1.subscriptions.service;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

// Intent: the answer to a sign-up never waits for its storing, so its time cannot tell a known address from a new
// one, and a visitor who got that answer is still signed up when the service stops straight after.
class SignUpQueueTest {

	private final SubscriptionService subscriptionService = mock(SubscriptionService.class);

	@Test
	void aFullQueueNeitherStoresOnTheCallersThreadNorFails() throws Exception {
		CountDownLatch filled = new CountDownLatch(1);
		List<Thread> storedOn = new CopyOnWriteArrayList<>();
		doAnswer(call -> {
			storedOn.add(Thread.currentThread());
			boolean filledMeanwhile = filled.await(2, TimeUnit.SECONDS);
			filled.countDown(); // if the caller is the one storing, only its first sign-up costs the wait
			return filledMeanwhile;
		}).when(subscriptionService).register(any(), any());
		SignUpQueue queue = new SignUpQueue(subscriptionService);

		// One being stored, a full queue behind it, and one too many
		for (int i = 0; i < SignUpQueue.CAPACITY + 2; i++) {
			queue.add(i + "@example.test", "UTC");
		}
		filled.countDown();
		queue.storeWhatIsWaiting();

		assertThat(storedOn).hasSize(SignUpQueue.CAPACITY + 1).doesNotContain(Thread.currentThread());
	}

	@Test
	void stoppingTheServiceStoresTheSignUpsStillWaiting() {
		List<String> stored = new CopyOnWriteArrayList<>();
		doAnswer(call -> {
			Thread.sleep(50); // a write takes time, so the later two are still waiting at the stop
			return stored.add(call.getArgument(0));
		}).when(subscriptionService).register(any(), any());

		try (var service = new AnnotationConfigApplicationContext()) {
			service.registerBean(SubscriptionService.class, () -> subscriptionService);
			service.register(SignUpQueue.class);
			service.refresh();
			SignUpQueue queue = service.getBean(SignUpQueue.class);
			List.of("ada@example.test", "bo@example.test", "cy@example.test").forEach(email -> queue.add(email, "UTC"));
		}

		assertThat(stored).containsExactly("ada@example.test", "bo@example.test", "cy@example.test");
	}
}
