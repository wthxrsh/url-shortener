# Shortie - URL Shortener

> Production-minded, test-driven URL shortener. Stateless **JWT** auth, **Redis** cache-aside with click analytics, and **PostgreSQL** persistence behind a layered Spring Boot API, paired with a **React + TypeScript** frontend.

| Checks | Value |
| --- | --- |
| Build | `./mvnw clean verify` passes |
| Unit + Integration tests | **64 tests — 0 failures / 0 errors / 0 skipped** |
| Code coverage | **98.4% lines · 97.9% instructions · 76.9% branches** |
| Coverage gate | enforced by JaCoCo (≥90% instr, ≥85% lines, ≥65% branches) |

---

## Table of Contents

- [Overview](#overview)
- [Features](#features)
- [Tech Stack](#tech-stack)
- [Architecture](#architecture)
- [Test Suite](#test-suite)
- [API Reference](#api-reference)
- [Database Design](#database-design)
- [Caching & Expiration](#caching--expiration)
- [Error Handling](#error-handling)
- [Getting Started](#getting-started)
- [Docker](#docker)
- [Deployment](#deployment)
- [Security & Operational Notes](#security--operational-notes)
- [Roadmap](#roadmap)

---

## Overview

Users sign up / log in with BCrypt-hashed credentials and receive a signed JWT. Authenticated users create a six-character short code for any `http(s)` URL; visiting that code issues an HTTP `302` redirect to the original destination and increments a per-link click counter. Reverse lookups are served from a Redis cache-aside layer (`1h` TTL, or expiration-aligned TTL for expiring links), while PostgreSQL remains the source of truth for URL records and analytics. Every URL is scoped to its owner, and statistics are private to the owner.

---

## Features

- **JWT authentication** — `POST /api/auth/signup` and `POST /api/auth/login` issue signed JWTs via JJWT; passwords are BCrypt-hashed.
- **Per-user responsibility** — URLs are owned by the creating user; `GET /api/urls/{code}/stats` is owner-only (`403` otherwise).
- **Short-code generation** — six-character codes from an alphanumeric alphabet, collision-checked against PostgreSQL and enforced at the column level.
- **Redirect + analytics** — `GET /{shortCode}` returns `302 Found` with the resolved URL and increments `clickCount` on every request (cache hits included).
- **Redis cache-aside** — cache populated on create, read first on redirect, rebuilt on miss; `1h` TTL for permanent links, `expiresAt`-aligned TTL for expiring ones.
- **Expiration** — optional `expiresAt`; creation rejects past times and lookups return `404` for expired links.
- **Structured errors** — a global `@RestControllerAdvice` maps exceptions to `{timestamp, status, error, message}` (`400/401/403/404/409`).
- **React + TypeScript frontend** — sign-up/login, shorten, copy, redirect, and stats UI over a Vite dev proxy.
- **Containerized** — Docker + Compose wiring for app, PostgreSQL, and Redis; non-root Docker image.

---

## Tech Stack

| Layer | Technology |
| --- | --- |
| Language / Runtime | **Java 25** |
| Backend framework | **Spring Boot 4.1** (Web MVC, Security, Data JPA, Validation, Data Redis) |
| Authentication | **JWT** (JJWT `io.jsonwebtoken`), **BCrypt** password hashing |
| Database | **PostgreSQL** (H2 in tests) |
| Cache | **Redis** |
| Frontend | **React 19 + TypeScript + Vite** |
| Build | **Maven** (with `mvnw` wrapper) |
| Testing | **JUnit Jupiter, Mockito, AssertJ, Spring Boot Test, JaCoCo** |
| Infra | **Docker, Docker Compose** |

---

## Architecture

Layered design: `@RestController` → service → Spring Data JPA repository; a `JwtAuthenticationFilter` validates bearer tokens before protected endpoints, and `RedisService` wraps cache I/O. Redis is a cache; PostgreSQL is the source of truth.

```mermaid
flowchart LR
    Client --> Controllers["AuthController<br/>UrlController / RedirectController"]
    Client --> AuthFilter["JwtAuthenticationFilter"]
    AuthFilter --> Controllers
    Controllers --> Services["AuthService / UrlService"]
    UrlService --> Repository[UrlRepository]
    Repository --> Postgres[(PostgreSQL)]
    UrlService --> RedisService[RedisService]
    RedisService --> Redis[(Redis)]
    AuthService --> Users[UserRepository]
    Users --> Postgres
```

**Redirect flow (cache-aside)**

```mermaid
flowchart TD
    GET["GET /{shortCode}"] --> R{Redis hit?}
    R -- yes --> INC["increment clickCount in PG"] --> OK["302 → cached URL"]
    R -- no --> DB["load Url from PostgreSQL"]
    DB --> MISS{"found & not expired?"}
    MISS -- no --> 404["404 Not Found"]
    MISS -- yes --> W["write cache w/ TTL"] --> INC2["increment clickCount"] --> OK2["302 → URL"]
```

---

## Test Suite

64 automated tests across three tiers, run with `./mvnw test` (coverage report at `target/site/jacoco/index.html`). The suite runs entirely **offline** — H2 replaces PostgreSQL and an in-memory `RedisTemplate` replaces Redis via a test configuration.

### Results

| Tier | Scope | Tests |
| --- | ---: |
| Unit (Mockito) | `JwtService`, `UrlService`, `AuthService`, `RedisService`, `UserService` | 30 |
| Repository (`@DataJpaTest`) | JPA mappings, uniqueness, round-trips | 9 |
| Integration (`@SpringBootTest` + MockMvc) | full security chain, auth, redirect, stats, expiry, cache | 24 |
| Smoke | Spring context boots with production-like wiring | 1 |
| **Total** | | **64** |

`Tests run: 64, Failures: 0, Errors: 0, Skipped: 0` — verified with `./mvnw clean verify`, which also enforces the JaCoCo gate.

### Coverage by package

| Package | Instruction coverage |
| --- | ---: |
| `controller` | 100.0% |
| `exception` | 100.0% |
| `security` | 100.0% |
| `service` | 98.8% |
| `entity` | 96.5% |
| `config` | 95.2% |
| `dto` | 94.7% |
| **Overall** | **97.9%** |

### Test classes

| Test class | Type | Covers |
| --- | --- | --- |
| `JwtServiceTest` | Unit | token generation, subject extraction, validity, expired & tampered tokens |
| `UrlServiceTest` | Unit | creation, collision retry, cache hit/miss, expiry, click increments, ownership |
| `AuthServiceTest` | Unit | signup, duplicate email, login success, wrong password, unknown email |
| `RedisServiceTest` | Unit | TTL'd / default saves, reads, deletes |
| `UserServiceTest` | Unit | user lookup, missing user |
| `UrlRepositoryTest` | `@DataJpaTest` | persistence round-trip, uniqueness, existence checks |
| `UserRepositoryTest` | `@DataJpaTest` | persistence round-trip, unique email, existence checks |
| `AuthenticationIntegrationTest` | Integration | signup/login contracts, `400/401/409`, bearer/expired/invalid tokens |
| `UrlFlowIntegrationTest` | Integration | create → redirect → stats, `403/404`, expiry, click count accumulation |
| `UrlShortenerApplicationTests` | Smoke | context boots |

### Testing approach

- **Unit tests** isolate business logic with Mockito (`UrlService`, `AuthService`, JWT handling), keeping suites fast with no Spring context.
- **`@DataJpaTest`** exercises real JPA mappings and DB constraints against H2.
- **Full integration tests** boot the application and drive it through `MockMvc` — the real `SecurityFilterChain`, `JwtAuthenticationFilter`, controllers, services, and repositories — against in-memory PostgreSQL (H2) and an in-memory fake Redis, so the whole request path is verified without external infrastructure.
- **JaCoCo coverage gate** fails the build below 90% instruction / 85% line / 65% branch coverage, keeping the suite honest as the codebase grows.

> Want the numbers locally?
> ```bash
> ./mvnw clean verify   # runs all tests, enforces coverage gate, builds the JAR
> ```

---

## API Reference

Base URL: `http://localhost:8080`

### `POST /api/auth/signup`

Creates an account and returns a signed JWT.

```bash
curl -i -X POST http://localhost:8080/api/auth/signup \
  -H 'Content-Type: application/json' \
  -d '{"name":"Harsh","email":"you@example.com","password":"password123"}'
```

```json
{ "token": "<jwt>", "name": "Harsh", "email": "you@example.com" }
```

`201` on success · `400` blank name / invalid email / password < 8 chars · `409` email already registered.

### `POST /api/auth/login`

```bash
curl -i -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"you@example.com","password":"password123"}'
```

`200` with the same token shape · `401` for unknown email or wrong password.

### `POST /api/urls` — *requires auth*

```bash
curl -i -X POST http://localhost:8080/api/urls \
  -H 'Authorization: Bearer <token>' -H 'Content-Type: application/json' \
  -d '{"originalUrl":"https://example.com/articles/spring"}'
```

Optional `expiresAt` (ISO-8601 local date-time):

```json
{ "originalUrl": "https://example.com", "expiresAt": "2026-12-31T23:59:59" }
```

`201` returns the persisted `Url` (six-character `shortCode`, `clickCount: 0`) · `400` invalid/blank URL or past `expiresAt` · `401` missing/invalid token.

### `GET /{shortCode}`

Resolves and redirects.

```
HTTP/1.1 302 Found
Location: https://example.com/articles/spring
```

`302` with `Location` · `404` unknown or expired code.

### `GET /api/urls/{shortCode}/stats` — *requires auth, owner-only*

```bash
curl -i http://localhost:8080/api/urls/aB3xY9/stats \
  -H 'Authorization: Bearer <token>'
```

`200` with the `Url` entity including `clickCount` · `404` unknown code · `403` another user's link · `401` unauthenticated.

---

## Database Design

| Column | Type / role | Constraints |
| --- | --- | --- |
| `id` | `Long` PK | identity |
| `original_url` | `String` | required, ≤ 2048 |
| `short_code` | `String` | required, ≤ 20, **unique** (`idx_short_code`) |
| `created_at` | `LocalDateTime` | required |
| `expires_at` | `LocalDateTime` | optional |
| `click_count` | `Long` | required, default `0` |
| `user_id` | FK → `users.id` | `@ManyToOne` |

| Column (users) | Type / role | Constraints |
| --- | --- | --- |
| `id` | `Long` PK | identity |
| `name` | `String` | required, ≤ 100 |
| `email` | `String` | required, **unique** (`idx_user_email`) |
| `password_hash` | `String` | BCrypt hash, never returned |
| `created_at` | `LocalDateTime` | required |

Schema is managed with `spring.jpa.hibernate.ddl-auto` (`update` in dev, `validate` in prod). Production should move to versioned migrations (Flyway/Liquibase).

---

## Caching & Expiration

- **Cache-aside**: created → cached; redirect → read Redis first; miss → load PG, validate, increment, repopulate.
- **TTL policy**: no `expiresAt` → `1h`; with `expiresAt` → `Duration.between(now, expiresAt)` so Redis evicts the entry at the link's expiration.
- **Click analytics**: `clickCount` increments synchronously on every successful redirect, including cache hits, and is always persisted.
- **PostgreSQL is authoritative**: on a cache miss the entity's `expiresAt` is re-checked; expired entries return `404`.

---

## Error Handling

`GlobalExceptionHandler` (`@RestControllerAdvice`) produces a stable envelope used by frontend and CLI consumers:

```json
{ "timestamp": "2026-08-19T12:05:00", "status": 404, "error": "Not Found", "message": "Short URL not found" }
```

| Exception | Status |
| --- | --- |
| `UrlNotFoundException` (missing / expired) | `404` |
| `UserAlreadyExistsException` | `409` |
| `InvalidCredentialsException` | `401` |
| `AccessDeniedException` (non-owner stats) | `403` |
| `IllegalArgumentException` (past expiry) | `400` |
| `MethodArgumentNotValidException` (DTO validation) | `400` |
| Unauthenticated request (security chain) | `401` |

---

## Getting Started

Prerequisites: **Java 25**, **Docker + Compose**, Maven (or use `./mvnw`).

```bash
# 1. Start PostgreSQL and Redis
docker compose up -d postgres redis

# 2. Boot the API
./mvnw spring-boot:run

# 3. Frontend (separate terminal)
cd frontend && npm install && npm run dev   # http://localhost:5173

# 4. Test drive
curl -i -X POST http://localhost:8080/api/auth/signup \
  -H 'Content-Type: application/json' \
  -d '{"name":"Harsh","email":"you@example.com","password":"password123"}'
```

The Vite dev proxy forwards `/api/*` and `/{shortCode}` redirects to `localhost:8080`.

Stop everything with `docker compose down`.

---

## Docker

- **`Dockerfile`** — `eclipse-temurin:25-jdk`, non-root `appuser`, runs the prebuilt JAR in `target/*.jar` on `8080`.
- **`docker-compose.yml`** — `app` (`url-shortener:1.0`, `8080`), `postgres` (`postgres:18`, host `5433`), `redis` (`redis:8`). Settings via `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, `JWT_SECRET`, `JWT_EXPIRATION_MS`.

```bash
./mvnw clean package -DskipTests
docker build -t url-shortener:1.0 .
docker compose up -d
```

> `docker compose down` keeps the `postgres_data` volume. Omit `-v` to preserve local data.

---

## Deployment

Free-tier friendly. A reverse proxy (Caddy/Nginx) serves the built frontend and routes `/api/*` and `/{shortCode}` to the backend under one domain, keeping requests same-origin.

- **Azure (recommended)** — Container Apps (or B1s VM) + PostgreSQL Flexible Server + Redis Cache, all free tier. Set env vars incl. a strong unique `JWT_SECRET`, `DDL_AUTO=validate`, `SHOW_SQL=false`, HTTPS via Caddy/Nginx, `pg_dump` backups.
- **AWS** — single free-tier EC2 running frontend + backend + PG + Redis via Compose, Caddy in front for auto TLS; Amplify/S3+CloudFront + ECS Fargate + RDS + ElastiCache for a managed, scalable setup.

Always verify current free-tier limits and prices before relying on them.

---

## Security & Operational Notes

- Passwords are **BCrypt-hashed**; plaintext is never stored or returned.
- **Stateless sessions** — no server-side session state; protected endpoints resolve the user from the JWT on every request.
- **Expired / tampered tokens** are rejected gracefully (`401`), never an unhandled `500`.
- Every URL request is authorized against its owner (`403` on cross-user access).
- **`JWT_SECRET`** is baked in only as a local-dev default — **always override** with a strong, unique value in any shared or public deployment.
- Rate limiting and abuse prevention are on the roadmap (below).

---

## Roadmap

- Rate limiting / abuse prevention.
- Custom aliases, URL update & delete endpoints.
- Email verification, password reset, refresh-token rotation (tokens currently live for 24h, no revocation).
- Event/streaming-based analytics (currently a synchronous counter).
- Flyway/Liquibase migrations (move off `ddl-auto=update`).
- Spring Boot Actuator, metrics, tracing, and central logging.
- Redis sentinel/cluster, app horizontal scaling.
- Frontend unit tests (Vitest + Testing Library).

---

## Author

[Harsh](https://github.com/wthxrsh)