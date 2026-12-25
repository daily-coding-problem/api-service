# API Service

## Checks

Run inside `flox activate`. There are no hosted workflows.

- Before each push, after committing:
  `bellows verify --repository daily-coding-problem/api-service --base origin/main --profile local`
  (Maven build, then the tests against a throwaway PostgreSQL 17).
