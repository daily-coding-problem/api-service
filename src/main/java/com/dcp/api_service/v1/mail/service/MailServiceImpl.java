package com.dcp.api_service.v1.mail.service;

import com.dcp.api_service.config.properties.Properties;
import com.dcp.api_service.v1.mail.entities.Email;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;
import java.util.concurrent.TimeUnit;

@Service
public class MailServiceImpl implements MailService {
	// Each send is one request to Resend, whose default limit is 10 a second. Half of that, because sends can arrive
	// closer together than they left, as the first ones do while the mail-service is still warming up, and the
	// mail-service tries a failed one again
	private static final long NANOS_BETWEEN_SENDS = TimeUnit.MILLISECONDS.toNanos(200);

	private long lastSendAt = System.nanoTime() - NANOS_BETWEEN_SENDS;

	private final RestTemplate restTemplate;
	private final Properties properties;

	public MailServiceImpl(RestTemplate restTemplate, Properties properties) {
		this.restTemplate = restTemplate;
		this.properties = properties;
	}

	// Only this form of the route puts an unsubscribe link in the email. The mail-service reads "premium"
	// as whether to include the solution
	@Override
	public String getEmailContentForProblem(String slug, String unsubscribeToken, boolean provideSolution) {
		String url = properties.getServices().getMail().getUrl() + "/api/v1/mail/problem/" + slug;
		Map<String, Object> recipient = Map.of("unsubscribeToken", unsubscribeToken, "premium", provideSolution);

		return call(HttpMethod.POST, url, recipient, String.class);
	}

	@Override
	public String getEmailContentForRandomProblem(boolean provideSolution) {
		String url = properties.getServices().getMail().getUrl() + "/api/v1/mail/problem/random?provide_solution=" + provideSolution;
		UriComponentsBuilder uriBuilder = UriComponentsBuilder.fromHttpUrl(url);
		return call(HttpMethod.GET, uriBuilder.toUriString(), null, String.class);
	}

	@Override
	public void sendEmail(Email email) {
		String url = properties.getServices().getMail().getUrl() + "/api/v1/mail/send";
		waitForTurnToSend();
		call(HttpMethod.POST, url, email, Void.class);
	}

	// Sleeps while holding the lock, so the daily job's threads go one at a time however many there are
	private synchronized void waitForTurnToSend() {
		try {
			TimeUnit.NANOSECONDS.sleep(lastSendAt + NANOS_BETWEEN_SENDS - System.nanoTime());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			// Not sent, so the daily job must not record it as sent
			throw new IllegalStateException("Interrupted while waiting to send", e);
		}

		lastSendAt = System.nanoTime();
	}

	// Set per call, not on the shared RestTemplate, so the token goes to the mail-service only
	private <T> T call(HttpMethod method, String url, Object body, Class<T> responseType) {
		HttpHeaders headers = new HttpHeaders();
		String serviceToken = properties.getServiceToken();

		if (serviceToken != null && !serviceToken.isBlank()) {
			headers.setBearerAuth(serviceToken);
		}

		try {
			return restTemplate.exchange(url, method, new HttpEntity<>(body, headers), responseType).getBody();
		} catch (RestClientResponseException e) {
			// Without e as the cause: its message is the mail-service's whole answer, the jobs log what this throws, and
			// Resend quotes an email address in some refusals. The mail-service's own log has the reason
			throw new RestClientException("The mail-service answered " + e.getStatusCode() + " to " + method + " " + url);
		}
	}
}
