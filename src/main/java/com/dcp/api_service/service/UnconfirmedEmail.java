package com.dcp.api_service.service;

import java.time.Instant;

/**
 * An email the mail-service was asked for and has not confirmed, so Resend may or may not have accepted it.
 *
 * @param status what user_seen_problems records once it is confirmed: PROBLEM_SENT or SOLUTION_SENT
 */
public record UnconfirmedEmail(Long problemId, String status, Instant firstAskedAt) {
}
