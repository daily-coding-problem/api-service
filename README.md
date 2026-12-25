# API Service
[![License: PolyForm Shield 1.0.0](https://img.shields.io/badge/License-PolyForm%20Shield%201.0.0-blue.svg)](https://polyformproject.org/licenses/shield/1.0.0/)

![Docker](https://img.shields.io/badge/-Docker-2496ED?style=flat-square&logo=Docker&logoColor=white)
![Linux](https://img.shields.io/badge/-Linux-FCC624?style=flat-square&logo=linux&logoColor=black)
![Java](https://img.shields.io/badge/-Java-007396?style=flat-square&logo=java&logoColor=white)
![Spring](https://img.shields.io/badge/-Spring-6DB33F?style=flat-square&logo=spring&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/-PostgreSQL-336791?style=flat-square&logo=postgresql&logoColor=white)
![Supabase](https://img.shields.io/badge/-Supabase-3ECF8E?style=flat-square&logo=supabase&logoColor=white)

API Service a modular service that obtains LeetCode problems and study plans from the database.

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
