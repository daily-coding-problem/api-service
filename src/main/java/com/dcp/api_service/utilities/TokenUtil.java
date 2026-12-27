package com.dcp.api_service.utilities;

import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.Base64;

public class TokenUtil {

	// The link in an email must keep working for 30 days after it is sent in the United States (CAN-SPAM) and for
	// 60 days in Canada (CASL)
	private static final int UNSUBSCRIBE_TOKEN_DAYS = 90;

	public static String generateSecureToken() {
		SecureRandom secureRandom = new SecureRandom();
		byte[] tokenBytes = new byte[24]; // 24 bytes generate 32 characters in base64
		secureRandom.nextBytes(tokenBytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);
	}

	public static Timestamp unsubscribeTokenExpiry() {
		return Timestamp.valueOf(LocalDateTime.now().plusDays(UNSUBSCRIBE_TOKEN_DAYS));
	}
}
