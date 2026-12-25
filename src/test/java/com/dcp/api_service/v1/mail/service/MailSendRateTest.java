package com.dcp.api_service.v1.mail.service;

import com.dcp.api_service.config.properties.Properties;
import com.dcp.api_service.v1.mail.entities.Email;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

// Intent: a daily mailing stays within Resend's documented default of 10 requests a second, however many threads the
// daily job sends with. The mail-service asks Resend once for each send it is given, so the sends are what is counted.
class MailSendRateTest {

	@Test
	void sendsNoMoreThanTenEmailsInAnySecond() throws Exception {
		List<Long> arrivals = Collections.synchronizedList(new ArrayList<>());
		HttpServer mailService = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		mailService.createContext("/api/v1/mail/send", exchange -> {
			arrivals.add(System.nanoTime());
			exchange.sendResponseHeaders(200, -1);
			exchange.close();
		});
		mailService.start();

		try {
			send(30, "http://127.0.0.1:" + mailService.getAddress().getPort());
		} finally {
			mailService.stop(0);
		}

		assertThat(arrivals).hasSize(30);
		List<Long> inOrder = arrivals.stream().sorted().toList();

		// Any 11 in a row must span more than a second
		for (int i = 10; i < inOrder.size(); i++) {
			assertThat(TimeUnit.NANOSECONDS.toMillis(inOrder.get(i) - inOrder.get(i - 10))).isGreaterThan(1000);
		}
	}

	// All at once, as the daily job's threads do when the emails are ready
	private static void send(int emails, String url) throws IOException, InterruptedException {
		Properties properties = new Properties();
		properties.getServices().getMail().setUrl(url);
		MailService sender = new MailServiceImpl(new RestTemplate(), properties);
		ExecutorService threads = Executors.newFixedThreadPool(emails);

		for (int n = 0; n < emails; n++) {
			Email email = new Email();
			email.setTo(n + "@send-rate.example.test");
			email.setSubject("Daily Coding Problem - Made up");
			email.setHtml("<p>Made up</p>");
			threads.submit(() -> sender.sendEmail(email));
		}

		threads.shutdown();
		assertThat(threads.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
	}
}
