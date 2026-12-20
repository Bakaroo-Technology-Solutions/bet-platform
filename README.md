# Sunset Bet

Sunset Bet is an initial, buildable repository scaffold for a sports betting platform targeting Ethiopia, with a structure intended to support future markets. This repository contains application shells and architecture guidance only; it does not implement betting, account, wallet, or payment functionality.

**Real-money functionality is disabled.** Any future production wagering or handling of real funds requires documented regulatory and operational approval. Development must use simulated events and funds.

## Components

- `bet-backend`: Java 25, Spring Boot modular monolith, Maven, MySQL, Flyway, Spring Security, JWT/OpenAPI foundations.
- `bet-admin`: React, TypeScript, Material UI administrator shell.
- `bet-player`: Flutter mobile app shell.
- `bet-web`: React, TypeScript player website shell.
- `infrastructure`: local Docker Compose dependencies and container build files.
- `scripts`: developer build helpers.
- `docs`: architecture, conventions, and delivery standards.

See [docs/architecture.md](docs/architecture.md) and [AGENTS.md](AGENTS.md) before contributing.
See [docs/cicd-deployment.md](docs/cicd-deployment.md) for branch protection, CI gates, environment setup, deployment approval, and backup/recovery requirements.

## Local development

Requirements: JDK 25, Maven 3.9+, Node.js 22+, npm, Docker Compose; Flutter stable is required for the mobile app. Start local dependencies with `docker compose -f infrastructure/docker-compose.yml up -d`, then build individual projects. See [docs/development.md](docs/development.md).
