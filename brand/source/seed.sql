-- Sample rows for the banner's throwaway database. The problem texts are written for this file.
INSERT INTO leetcode.problems (question_id, title, slug, content, difficulty, topics, companies, hints, link) VALUES
  (1, 'Two Sum', 'two-sum', 'Find two numbers that add up to a target.', 'Easy',
   '{Array,Hash Table}', '{}', '{Remember the numbers you have already seen.}', 'https://leetcode.com/problems/two-sum/'),
  (20, 'Valid Parentheses', 'valid-parentheses', 'Check that every bracket closes in order.', 'Easy',
   '{String,Stack}', '{}', '{The last bracket opened closes first.}', 'https://leetcode.com/problems/valid-parentheses/'),
  (56, 'Merge Intervals', 'merge-intervals', 'Combine the intervals that overlap.', 'Medium',
   '{Array,Sorting}', '{}', '{Sort by where each interval starts.}', 'https://leetcode.com/problems/merge-intervals/'),
  (200, 'Number of Islands', 'number-of-islands', 'Count the patches of land in a grid.', 'Medium',
   '{Graph,Matrix}', '{}', '{Visit each patch once.}', 'https://leetcode.com/problems/number-of-islands/');

INSERT INTO leetcode.study_plans (slug, name, description, expected_number_of_problems) VALUES
  ('top-interview-150', 'Top Interview 150', 'Common interview questions', 150),
  ('leetcode-75', 'LeetCode 75', 'A shorter interview set', 75);
