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

@Service
public class MailServiceImpl implements MailService {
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
		call(HttpMethod.POST, url, email, Void.class);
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
