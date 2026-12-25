package com.dcp.api_service.config;

import com.dcp.api_service.config.properties.Properties;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.List;

@Configuration
public class WebSecurityConfig {

	private final Environment env;
	private final Properties.WebSecurity webSecurity;
	private final String serviceToken;

	public WebSecurityConfig(Environment env, Properties properties) {
		this.env = env;
		this.webSecurity = properties.getWebSecurity();
		this.serviceToken = properties.getServiceToken();
	}

	@Bean
	public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		if (isTestProfile()) {
			http.csrf(AbstractHttpConfigurer::disable)
				.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
		} else {
			// Configure CORS
			http.cors(cors -> cors.configurationSource(corsConfigurationSource()));

			// Configure headers disabling frame options and XSS protection
			http.headers(headers ->
				headers.frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
					.xssProtection(HeadersConfigurer.XXssConfig::disable));

			// Disable CSRF
			http.csrf(AbstractHttpConfigurer::disable);

			// What visitors may do is listed; anything else, a route added later included, needs the token
			http.authorizeHttpRequests(auth -> auth
				// Otherwise a visitor's bad request is answered 403 in place of its own error
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				// Subscriber records are served to nobody, the token's holder included
				.requestMatchers("/api/v1/users/**").denyAll()
				.requestMatchers(HttpMethod.GET, "/api/v1/problems/**", "/api/v1/study-plans/**").permitAll()
				.requestMatchers(HttpMethod.HEAD, "/api/v1/problems/**", "/api/v1/study-plans/**").permitAll()
				.requestMatchers(HttpMethod.POST, "/api/v1/subscriptions/subscribe", "/api/v1/subscriptions/unsubscribe").permitAll()
				// The emailed link: these only show the confirm page
				.requestMatchers(HttpMethod.GET, "/api/v1/subscriptions/unsubscribe").permitAll()
				.requestMatchers(HttpMethod.HEAD, "/api/v1/subscriptions/unsubscribe").permitAll()
				.anyRequest().access((authentication, context) ->
					new AuthorizationDecision(carriesServiceToken(context.getRequest()))));
		}

		return http.build();
	}

	@Bean
	CorsConfigurationSource corsConfigurationSource() {
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOrigins(webSecurity.getCorsAllowedOrigins());
		configuration.setAllowedMethods(List.of("POST", "GET"));
		configuration.setAllowedHeaders(Collections.singletonList("*"));

		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/**", configuration);

		return source;
	}

	private boolean carriesServiceToken(HttpServletRequest request) {
		String header = request.getHeader(HttpHeaders.AUTHORIZATION);

		// The scheme's name is case-insensitive (RFC 9110), as the mail-service also reads it; the token is not
		if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7) || serviceToken == null || serviceToken.isBlank()) {
			return false;
		}

		// Constant time, so response timing does not reveal how much of a guess matched
		return MessageDigest.isEqual(header.substring(7).getBytes(StandardCharsets.UTF_8),
			serviceToken.getBytes(StandardCharsets.UTF_8));
	}

	private boolean isTestProfile() {
		for (String profile : env.getActiveProfiles()) {
			if (profile.equalsIgnoreCase("test")) {
				return true;
			}
		}

		return false;
	}
}
