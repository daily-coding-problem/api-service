package com.dcp.api_service.service;

import com.dcp.api_service.v1.leetcode.entities.Problem;
import com.dcp.api_service.v1.leetcode.entities.StudyPlanProblem;
import com.dcp.api_service.v1.leetcode.repository.ProblemRepository;
import com.dcp.api_service.v1.leetcode.repository.StudyPlanProblemRepository;
import com.dcp.api_service.v1.users.entities.User;
import com.dcp.api_service.v1.users.entities.UserSeenProblems;
import com.dcp.api_service.v1.users.entities.UserStudyPlan;
import com.dcp.api_service.v1.users.repository.UserRepository;
import com.dcp.api_service.v1.users.repository.UserSeenProblemsRepository;
import com.dcp.api_service.v1.users.repository.UserStudyPlanRepository;
import com.dcp.api_service.utilities.DateUtil;
import com.dcp.api_service.utilities.TokenUtil;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class UserProblemService {
	private final UserSeenProblemsRepository userSeenProblemsRepository;
	private final StudyPlanProblemRepository studyPlanProblemRepository;
	private final ProblemRepository problemRepository;
	private final UserStudyPlanRepository userStudyPlanRepository;

	private final EmailService emailService;
	private final UserRepository userRepository;

	private static final Logger logger = LoggerFactory.getLogger(UserProblemService.class);

	public UserProblemService(UserSeenProblemsRepository userSeenProblemsRepository, StudyPlanProblemRepository studyPlanProblemRepository,
	                      ProblemRepository problemRepository, UserStudyPlanRepository userStudyPlanRepository, EmailService emailService,
	                      UserRepository userRepository) {
		this.userSeenProblemsRepository = userSeenProblemsRepository;
		this.studyPlanProblemRepository = studyPlanProblemRepository;
		this.problemRepository = problemRepository;
		this.userStudyPlanRepository = userStudyPlanRepository;
		this.emailService = emailService;
		this.userRepository = userRepository;
	}

	// Leaves the email in unconfirmed, by user id, unless the mail-service confirmed it and that was recorded
	public void processUserProblem(User user, Map<Long, UnconfirmedEmail> unconfirmed) {
		Problem nextProblem = getNextUnseenOrPendingProblem(user);

		if (nextProblem == null) {
			logger.info("No unseen or pending problems left for user: {}", user.getEmail());
			return;
		}

		Optional<UserSeenProblems> userSeenProblemOpt = userSeenProblemsRepository.findByUserIdAndProblemId(user.getId(), nextProblem.getId());
		boolean userHasSeenProblem = userSeenProblemOpt.isPresent();

		if (!userHasSeenProblem) {
			logger.info("Sending problem {} to user: {}", nextProblem.getTitle(), user.getEmail());
			send(user, nextProblem, "PROBLEM_SENT", unconfirmed);
			return;
		}

		UserSeenProblems userSeenProblem = userSeenProblemOpt.get(); // Get the actual object

		if (user.isPremium() && "PROBLEM_SENT".equals(userSeenProblem.getStatus()) &&
			DateUtil.isOneDayLater(userSeenProblem.getProblemSentAt())) {
			logger.info("Sending solution for problem {} to premium user: {}", nextProblem.getTitle(), user.getEmail());
			send(user, nextProblem, "SOLUTION_SENT", unconfirmed);
			return;
		}

		logger.info("No further actions required for user: {}", user.getEmail());
	}

	// Asks for the email chosen the first time. Choosing anew could pick another one, such as a solution that has come
	// due since, and the first would wait for the next daily run, when Resend may deliver it a second time
	public void askAgain(User user, Map<Long, UnconfirmedEmail> unconfirmed) {
		UnconfirmedEmail email = unconfirmed.get(user.getId());

		// A first request that hung can finish after the round has read who is left
		if (email == null) {
			return;
		}

		// Read now, because this copy of the user is as old as its batch, and they may have unsubscribed since
		if (userRepository.isStoredAsAnonymized(user.getId())) {
			unconfirmed.remove(user.getId());
			return;
		}

		Problem problem = problemRepository.findById(email.problemId()).orElseThrow();
		logger.info("Asking again for the {} email of problem {} to user: {}", email.status(), problem.getTitle(), user.getEmail());
		send(user, problem, email.status(), unconfirmed);
	}

	private void send(User user, Problem problem, String status, Map<Long, UnconfirmedEmail> unconfirmed) {
		// Before the request, so that one which never returns counts as unconfirmed too
		unconfirmed.put(user.getId(), new UnconfirmedEmail(problem.getId(), status));
		renewUnsubscribeToken(user);

		if ("SOLUTION_SENT".equals(status)) {
			emailService.sendSolution(user, problem);
		} else {
			emailService.sendProblem(user, problem);
		}

		markProblemAsSeen(user, problem, status);
		unconfirmed.remove(user.getId());
	}

	// Stored before the email leaves, so the link in it works for a week from now
	private void renewUnsubscribeToken(User user) {
		Timestamp now = Timestamp.valueOf(LocalDateTime.now());

		if (user.getUnsubscribeToken() == null || user.getUnsubscribeTokenExpiresAt().before(now)) {
			user.setUnsubscribeToken(TokenUtil.generateSecureToken());
		}

		user.setUnsubscribeTokenExpiresAt(Timestamp.valueOf(LocalDateTime.now().plusDays(7)));
		userRepository.updateUnsubscribeToken(user.getId(), user.getUnsubscribeToken(), user.getUnsubscribeTokenExpiresAt());
	}

	private Problem getNextUnseenOrPendingProblem(User user) {
		// Iterate over all study plans of the user
		// Queried, because this runs off the request thread where user.getStudyPlans() cannot load
		for (UserStudyPlan userStudyPlan : userStudyPlanRepository.findByUserId(user.getId())) {
			if (userStudyPlan.getFinishedAt() != null) {
				logger.debug("Skipping finished study plan: {}", userStudyPlan.getStudyPlanId());
				continue; // Skip finished study plans
			}

			// Fetch all problems associated with the current study plan
			List<StudyPlanProblem> problems = studyPlanProblemRepository.findByStudyPlanId(userStudyPlan.getStudyPlanId());

			// A plan whose problems are not loaded yet is waiting, not finished
			if (problems.isEmpty()) {
				continue;
			}

			for (StudyPlanProblem studyPlanProblem : problems) {
				Problem problem = studyPlanProblem.getProblem();
				Optional<UserSeenProblems> seenProblemOpt = userSeenProblemsRepository.findByUserIdAndProblemId(user.getId(), problem.getId());

				// If the problem has not been seen, return it
				if (seenProblemOpt.isEmpty()) {
					logger.debug("Found unseen problem: {} for user: {}", problem.getTitle(), user.getEmail());
					return problem;
				}

				UserSeenProblems seenProblem = seenProblemOpt.get(); // Get the actual UserSeenProblems object

				// Check if the user is premium and if the problem is pending
				if (user.isPremium() && "PROBLEM_SENT".equals(seenProblem.getStatus()) && DateUtil.isOneDayLater(seenProblem.getProblemSentAt())) {
					logger.debug("Found pending problem: {} for premium user: {}", problem.getTitle(), user.getEmail());
					return problem;
				}
			}

			// If all problems in this study plan have been seen and the solutions have been sent, mark it as finished
			markStudyPlanAsFinished(userStudyPlan);
			logger.info("Marked study plan {} as finished for user: {}", userStudyPlan.getStudyPlanId(), user.getEmail());
		}

		// Return null if no unseen or pending problems are found
		logger.info("No unseen or pending problems found for user: {}", user.getEmail());
		return null;
	}

	private void markStudyPlanAsFinished(UserStudyPlan userStudyPlan) {
		userStudyPlan.setFinishedAt(new java.sql.Timestamp(System.currentTimeMillis()));
		userStudyPlanRepository.save(userStudyPlan);
		logger.info("Study plan {} marked as finished.", userStudyPlan.getStudyPlanId());
	}

	private void markProblemAsSeen(User user, Problem problem, String status) {
		Optional<UserSeenProblems> seenProblemOpt = userSeenProblemsRepository.findByUserIdAndProblemId(user.getId(), problem.getId());

		UserSeenProblems seenProblem = seenProblemOpt.orElseGet(() -> {
			// Create a new record if this is the first time the user sees the problem.
			UserSeenProblems newSeenProblem = new UserSeenProblems();
			newSeenProblem.setUser(user);
			newSeenProblem.setProblem(problem);
			newSeenProblem.setStatus(status);

			if ("PROBLEM_SENT".equals(status)) {
				newSeenProblem.setProblemSentAt(new Timestamp(System.currentTimeMillis()));
			}

			return newSeenProblem;
		});

		// Update the status for existing records
		seenProblem.setStatus(status);

		// Set the solution sent time if the status is "SOLUTION_SENT"
		if ("SOLUTION_SENT".equals(status)) {
			seenProblem.setSolutionSentAt(new Timestamp(System.currentTimeMillis()));
		}

		userSeenProblemsRepository.save(seenProblem); // Save the new or updated record
	}

}
