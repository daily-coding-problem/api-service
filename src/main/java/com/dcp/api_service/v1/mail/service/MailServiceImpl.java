package com.dcp.api_service.v1.mail.service;

import com.dcp.api_service.config.properties.Properties;
import com.dcp.api_service.v1.mail.entities.Email;
import com.dcp.api_service.v1.users.entities.User;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

@Service
public class MailServiceImpl implements MailService {
	private final RestTemplate restTemplate;
	private final Properties properties;

	public MailServiceImpl(RestTemplate restTemplate, Properties properties) {
		this.restTemplate = restTemplate;
		this.properties = properties;
	}

	@Override
	public String getEmailContentForProblem(String slug, User user) {
		String url = properties.getServices().getMail().getUrl() + "/api/v1/mail/problem/" + slug + "?provide_solution=" + user.isPremium();
		UriComponentsBuilder uriBuilder = UriComponentsBuilder.fromHttpUrl(url);

		return call(HttpMethod.POST, uriBuilder.toUriString(), user, String.class);
	}

	@Override
	public String getEmailContentForProblem(String slug, boolean provideSolution) {
		String url = properties.getServices().getMail().getUrl() + "/api/v1/mail/problem/" + slug + "?provide_solution=" + provideSolution;
		UriComponentsBuilder uriBuilder = UriComponentsBuilder.fromHttpUrl(url);
		return call(HttpMethod.GET, uriBuilder.toUriString(), null, String.class);
	}

	@Override
	public String getEmailContentForRandomProblem(boolean provideSolution) {
		String url = properties.getServices().getMail().getUrl() + "/api/v1/mail/problem/random?provide_solution=" + provideSolution;
		UriComponentsBuilder uriBuilder = UriComponentsBuilder.fromHttpUrl(url);
		return call(HttpMethod.GET, uriBuilder.toUriString(), null, String.class);
	}

	@Override
	public void sendEmail(Email email) {
		String url = properties.getServices().getMail().getUrl() + "/api/v1/mail/send/problem/random";
		call(HttpMethod.POST, url, email, Void.class);
	}

	// Set per call, not on the shared RestTemplate, so the token goes to the mail-service only
	private <T> T call(HttpMethod method, String url, Object body, Class<T> responseType) {
		HttpHeaders headers = new HttpHeaders();
		String serviceToken = properties.getServiceToken();

		if (serviceToken != null && !serviceToken.isBlank()) {
			headers.setBearerAuth(serviceToken);
		}

		return restTemplate.exchange(url, method, new HttpEntity<>(body, headers), responseType).getBody();
	}
}
