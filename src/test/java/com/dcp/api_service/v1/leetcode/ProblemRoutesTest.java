package com.dcp.api_service.v1.leetcode;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Intent: a database made from schema.sql answers /problems, /problems/{slug} and /problems/random
// with the topics, companies and hints stored in the problems table's columns.
@SpringBootTest
@AutoConfigureMockMvc
class ProblemRoutesTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JdbcTemplate jdbc;

	@BeforeEach
	void storeTheProblemAsTheScraperDoes() {
		jdbc.update("""
			INSERT INTO leetcode.problems (question_id, title, slug, content, difficulty, topics, companies, hints, link)
			VALUES (1, 'Two Sum', 'two-sum', 'Given an array of integers', 'Easy', '{Array,"Hash Table"}',
				'{Amazon,Google}', '{"Use a hash map"}', 'https://leetcode.com/problems/two-sum')
			""");
	}

	@AfterEach
	void removeTheProblem() {
		jdbc.update("DELETE FROM leetcode.problems WHERE question_id = 1 AND slug = 'two-sum'");
	}

	@Test
	void listsTheProblem() throws Exception {
		expectTheProblem(mockMvc.perform(get("/api/v1/problems")), "$[0]");
	}

	@Test
	void answersBySlug() throws Exception {
		expectTheProblem(mockMvc.perform(get("/api/v1/problems/two-sum")), "$");
	}

	@Test
	void answersARandomProblem() throws Exception {
		expectTheProblem(mockMvc.perform(get("/api/v1/problems/random")), "$");
	}

	private void expectTheProblem(ResultActions result, String at) throws Exception {
		result.andExpect(status().isOk())
			.andExpect(jsonPath(at + ".slug").value("two-sum"))
			.andExpect(jsonPath(at + ".topics", contains("Array", "Hash Table")))
			.andExpect(jsonPath(at + ".companies", contains("Amazon", "Google")))
			.andExpect(jsonPath(at + ".hints", contains("Use a hash map")));
	}
}
