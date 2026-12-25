package com.dcp.api_service.v1.mail.service;

import com.dcp.api_service.v1.mail.entities.Email;

public interface MailService {
	String getEmailContentForProblem(String slug, String unsubscribeToken, boolean provideSolution);

	String getEmailContentForRandomProblem(boolean provideSolution);

	void sendEmail(Email email);
}
