package com.dcp.api_service.v1.mail.service;

import com.dcp.api_service.config.properties.Properties;
import com.dcp.api_service.v1.mail.entities.Email;
import com.dcp.api_service.v1.users.entities.User;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

// Intent: this service's calls to the mail-service carry Authorization: Bearer <DCP_SERVICE_TOKEN>.
class MailServiceImplTest {

	private static final String MAIL = "http://mail.example.test/api/v1/mail";

	private final RestTemplate restTemplate = new RestTemplate();
	private final MockRestServiceServer server = MockRestServiceServer.createServer(restTemplate);
	private final Properties properties = new Properties();

	@Test
	void sendsTheTokenOnEveryCall() {
		MailService mail = serviceWithToken("made-up-secret");
		expectSigned(HttpMethod.POST, "/problem/made-up?provide_solution=false");
		expectSigned(HttpMethod.GET, "/problem/made-up?provide_solution=true");
		expectSigned(HttpMethod.GET, "/problem/random?provide_solution=false");
		expectSigned(HttpMethod.POST, "/send/problem/random");

		mail.getEmailContentForProblem("made-up", new User());
		mail.getEmailContentForProblem("made-up", true);
		mail.getEmailContentForRandomProblem(false);
		mail.sendEmail(new Email());

		server.verify();
	}

	@Test
	void sendsNoHeaderWhenTheTokenIsUnset() {
		MailService mail = serviceWithToken("");
		server.expect(requestTo(MAIL + "/send/problem/random"))
			.andExpect(headerDoesNotExist(HttpHeaders.AUTHORIZATION))
			.andRespond(withSuccess());

		mail.sendEmail(new Email());

		server.verify();
	}

	private MailService serviceWithToken(String token) {
		properties.getServices().getMail().setUrl("http://mail.example.test");
		properties.setServiceToken(token);
		return new MailServiceImpl(restTemplate, properties);
	}

	private void expectSigned(HttpMethod method, String path) {
		server.expect(requestTo(MAIL + path))
			.andExpect(method(method))
			.andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer made-up-secret"))
			.andRespond(withSuccess("<p>made-up</p>", MediaType.TEXT_HTML));
	}
}
