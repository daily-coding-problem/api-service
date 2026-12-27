<h1>
  <img src="brand/logo.svg" width="44" height="44" align="absmiddle" alt=""> API Service
</h1>

<p>
  <picture>
    <source media="(prefers-reduced-motion: reduce)" srcset="brand/banner.png">
    <img src="brand/banner.gif" width="800" alt="API Service, problems and study plans as JSON: one problem, every problem, a random one, and study plans.">
  </picture>
</p>

<p>
  <a href="src"><img src="https://img.shields.io/badge/Java%2022-code-FFCDB8?style=flat-square&labelColor=17121F&logo=openjdk&logoColor=FFCDB8" alt="Written in Java 22"></a>
  <a href="pom.xml"><img src="https://img.shields.io/badge/Spring%20Boot%203-server-FFCDB8?style=flat-square&labelColor=17121F&logo=springboot&logoColor=FFCDB8" alt="Runs on Spring Boot 3"></a>
  <a href="src/main/resources/schema.sql"><img src="https://img.shields.io/badge/PostgreSQL-data-FFCDB8?style=flat-square&labelColor=17121F&logo=postgresql&logoColor=FFCDB8" alt="Data in PostgreSQL"></a>
  <a href="pom.xml"><img src="https://img.shields.io/badge/Maven-build-FFCDB8?style=flat-square&labelColor=17121F&logo=apachemaven&logoColor=FFCDB8" alt="Built with Maven"></a>
  <a href="compose.yaml"><img src="https://img.shields.io/badge/Docker-run-FFCDB8?style=flat-square&labelColor=17121F&logo=docker&logoColor=FFCDB8" alt="Runs in Docker"></a>
  <a href=".flox/env/manifest.toml"><img src="https://img.shields.io/badge/Flox-dev%20env-FFCDB8?style=flat-square&labelColor=17121F" alt="Developed and checked with Flox"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/PolyForm%20Shield%201.0.0-license-FFCDB8?style=flat-square&labelColor=17121F" alt="PolyForm Shield 1.0.0 license"></a>
</p>

The API behind Daily Coding Problem: it serves problems and study plans from PostgreSQL.

## Table of Contents

- [Features](#features)
- [Prerequisites](#prerequisites)
- [Installation](#installation)
- [Configuration](#configuration)
- [Usage](#usage)
- [License](#license)

## Features

- **API Endpoints**: Provides endpoints to obtain LeetCode problems and study plans.
- **Database Integration**: Connects to a PostgreSQL database to obtain data.
- **Docker Support**: Can be run in a Docker container.
- **Logging**: Logs information to the console.
- **Testing**: Includes unit tests for the service.
- **GDPR Compliance**: Ensures data protection and privacy for all individuals.
- **Security**: Protects against security threats and vulnerabilities.

## Prerequisites

Before you begin, ensure you have met the following requirements:

- Docker and Docker Compose installed on your machine.
- Java 22 or higher installed on your machine.
- Maven installed on your machine.
- [PostgreSQL database](https://github.com/daily-coding-problem/database).

## Installation

**Clone the Repository**

```sh
git clone https://github.com/daily-coding-problem/api-service.git
cd api-service
```

**Install Dependencies**

```sh
mvn -ntp dependency:go-offline
```

**Setup Docker**

If you would like to use Docker, ensure Docker and Docker Compose are installed on your machine. If not, follow the installation guides for [Docker](https://docs.docker.com/get-docker/) and [Docker Compose](https://docs.docker.com/compose/install/).

**Build Docker Images**

```sh
docker compose build api-service
```

**Create the Network**

```sh
docker network create dcp
```

## Configuration

**Environment Variables**

Create a `.env` file in the project root with the content found in the [`.env.example`](/.env.example) file.

**Service Token**

Set `DCP_SERVICE_TOKEN` to a long random secret, such as the output of `openssl rand -hex 32`, and give the mail-service the same value. Never commit it. Without Docker, export it in your shell, because `mvn spring-boot:run` does not read `.env`.

Visitors can read problems and study plans, subscribe and unsubscribe. `/api/v1/users` is refused to everyone. Every other request, including running a job or adding or changing a problem or study plan, needs this header:

```
Authorization: Bearer <DCP_SERVICE_TOKEN>
```

When the variable is unset or empty, those requests are refused for everyone. This service sends the same header on its calls to the mail-service.

## Usage

Start the service with Docker:

```sh
docker compose up -d api-service && docker compose logs -f api-service
```

Or without Docker:

```sh
mvn spring-boot:run
```

### Send Rate

The service asks the mail-service to send at most 5 emails a second, one every 200 ms. Each send is one request to [Resend](https://resend.com/docs/api-reference/introduction), whose default limit is 10 requests a second; the other half is room for sends that bunch up on the way and for the mail-service trying a failed one again. A mailing to 500 subscribers therefore takes at least 100 seconds. The pace is kept by each running instance on its own.

### Unconfirmed Daily Emails

The daily job records an email as sent only when the mail-service confirms it. An email that got an error or no answer may still have arrived, so the job asks for that same email again 1, 3, 7 and 15 hours after the run began, until it is confirmed. The mail-service [does not deliver a repeat within 24 hours](https://github.com/daily-coding-problem/mail-service#configuration), so a subscriber who already has the email gets no second copy. Someone who has unsubscribed since is left out. While the job is disabled in `cron_jobs`, the rounds of its scheduled runs ask for nothing.

After the last round, or when this service restarts before one, the next daily run asks for the email again.

The unsubscribe link in an email works for 90 days after the last email that subscriber was sent, because every email renews it. The United States asks for at least 30 days after an email is sent, and Canada for 60.

## Running Tests

Run the checks with a local check runner, from inside this repository's [Flox](https://flox.dev) environment (`flox activate`):

```sh
bellows verify --repository daily-coding-problem/api-service --base origin/main --profile local
```

This runs the Maven build, then the tests with the `test` profile against a throwaway PostgreSQL 17 that is started on `127.0.0.1` and deleted afterwards.

To run only the tests, without the check runner, run this from the same environment:

```sh
flox activate -- bash scripts/with-postgres.sh -f src/main/resources/schema.sql mvn test -Dspring.profiles.active=test
```

The hosted check this replaces ran by itself on GitHub's Ubuntu runners for every push and pull request to `main`, reported its result on the pull request, and read the `DB_USERNAME` and `DB_PASSWORD` repository secrets. This check does none of that: it runs only when you run it, on your computer, and reports nothing to GitHub.

## License

This project is licensed under the [PolyForm Shield License 1.0.0](https://polyformproject.org/licenses/shield/1.0.0/) -- see [LICENSE](LICENSE) for details.
