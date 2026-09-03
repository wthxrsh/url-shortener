# URL Shortener

A full-stack URL shortener with a Spring Boot backend and a React (TypeScript + Vite) frontend. Users sign up / log in with JWT authentication, create short codes for HTTP(S) URLs, and each short-code request redirects to its original URL while the click count is recorded.

## Features

- JWT-based authentication: sign up and log in (`/api/auth/signup`, `/api/auth/login`) with BCrypt-hashed passwords.
- Multi-user ownership: every URL is owned by the user who created it; stats are private to the owner.
- Create a six-character short code for a validated HTTP(S) URL.
- Check generated codes against PostgreSQL and enforce uniqueness at the database column level.
- Persist URL records, creation time, optional expiration time, click count, and owner in PostgreSQL.
- Redirect `/{shortCode}` requests with HTTP `302 Found`.
- Reject expired links when they are loaded from PostgreSQL.
- Cache short-code-to-original-URL mappings in Redis using cache-aside reads.
- Use a one-hour Redis TTL for non-expiring URLs and an expiration-aligned TTL for expiring URLs.
- Increment and persist the click count on each successful redirect, including Redis cache hits.
- Validate requests and return structured error responses (400 / 401 / 403 / 404 / 409).
- React + TypeScript frontend with sign-up / log-in, shorten, copy, and stats UI.
- Run the application, PostgreSQL, and Redis with Docker and Docker Compose.

## Tech Stack

- Java 25
- Spring Boot 4.1.0
- Spring MVC / Spring Web MVC
- Spring Security (JWT authentication)
- JWT (JSON Web Tokens) via `io.jsonwebtoken` (JJWT)
- Spring Data JPA (Hibernate)
- Spring Data Redis
- PostgreSQL 18
- Redis 8
- Jakarta Bean Validation
- React + TypeScript + Vite (frontend)
- Maven (with Maven Wrapper)
- Docker and Docker Compose
- JUnit Jupiter / Spring Boot test starters

## Architecture

The application follows a simple layered design. Controllers expose HTTP endpoints, `AuthService` handles registration and login and issues JWTs, `UrlService` contains shortening, lookup, expiration, and click-count logic, `UrlRepository` persists `Url` entities, and `RedisService` wraps Redis string operations. A `JwtAuthenticationFilter` validates bearer tokens on protected endpoints and each URL belongs to the authenticated user. Redis is a cache; PostgreSQL remains the source of persistent URL and analytics data.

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

## Request Flow

### A. Authentication (sign up / log in)

`POST /api/auth/signup` validates the request and rejects an email that is already registered (`409`). It BCrypt-hashes the password, stores the user, and returns a signed JWT plus name and email. `POST /api/auth/login` verifies the credentials and returns the same token shape, or a `401` on failure. Protected endpoints require an `Authorization: Bearer <token>` header; the `JwtAuthenticationFilter` parses the token and loads the matching user before the request reaches the controller.

### B. Creating a short URL

`POST /api/urls` (authenticated) validates the request body, generates a random code, checks PostgreSQL for a collision, validates that an optional expiration is in the future, and saves the entity owned by the current user. The service then writes the original URL to Redis: for an expiring URL, with a TTL calculated from `expiresAt`; otherwise, with a one-hour TTL.

### C. Redirecting using a short code

`GET /{shortCode}` asks `UrlService` for the original URL. On success, the controller sends `302 Found` with the original URL in the `Location` header.

### D. Redis cache hit

If Redis contains a value under the short code, the service increments the URL's click count in PostgreSQL and returns the cached original URL. The cache-hit branch does not query the entity to evaluate its `expiresAt` value; expiration is normally bounded by the TTL written to Redis.

### E. Redis cache miss

On a miss, the service loads the URL entity from PostgreSQL. It returns `404` if there is no matching code or if `expiresAt` is before the current time. For a valid URL, it increments the click count, repopulates Redis with the applicable TTL, and returns the original URL.

### F. URL expiration

An optional `expiresAt` is stored as a `LocalDateTime`. Creation rejects a time in the past. On a PostgreSQL-backed lookup, a link is treated as expired when its expiration is before the current time. Expiring links are cached only until the calculated expiration time.

### G. Click tracking

Each successful redirect increments `clickCount` by one and saves the entity through `UrlRepository`. The statistics endpoint returns the persisted entity, including this count. Click updates are synchronous and occur even when the URL value came from Redis.

## API Endpoints

### Sign up

`POST /api/auth/signup`

Creates a user account and returns a signed JWT.

Request body:

```json
{
  "name": "Harsh",
  "email": "you@example.com",
  "password": "password123"
}
```

Example response (`201 Created`):

```json
{
  "token": "<jwt>",
  "name": "Harsh",
  "email": "you@example.com"
}
```

Relevant status codes: `201 Created`; `400 Bad Request` for validation failures (blank name, invalid email, password shorter than 8 characters); `409 Conflict` when the email is already registered.

### Log in

`POST /api/auth/login`

Verifies credentials and returns a signed JWT.

Request body:

```json
{
  "email": "you@example.com",
  "password": "password123"
}
```

Example response (`200 OK`):

```json
{
  "token": "<jwt>",
  "name": "Harsh",
  "email": "you@example.com"
}
```

Relevant status codes: `200 OK`; `401 Unauthorized` for an unknown email or incorrect password.

The returned `token` is used as `Authorization: Bearer <token>` on protected endpoints.

### Create a short URL

`POST /api/urls`

**Requires authentication** (`Authorization: Bearer <token>`). Creates and persists a URL record owned by the current user.

Request body:

```json
{
  "originalUrl": "https://example.com/articles/spring",
  "expiresAt": "2026-12-31T23:59:59"
}
```

`expiresAt` is optional and uses an ISO-8601 local date-time when supplied.

```bash
curl -i -X POST http://localhost:8080/api/urls \
  -H 'Authorization: Bearer <token>' \
  -H 'Content-Type: application/json' \
  -d '{"originalUrl":"https://example.com/articles/spring"}'
```

Example response (`201 Created`):

```json
{
  "id": 1,
  "originalUrl": "https://example.com/articles/spring",
  "shortCode": "aB3xY9",
  "createdAt": "2026-08-19T12:00:00",
  "expiresAt": null,
  "clickCount": 0
}
```

Relevant status codes: `201 Created`; `400 Bad Request` when bean validation rejects a blank URL or one that does not begin with `http://` or `https://`, or when an expiration time is in the past (`IllegalArgumentException` is handled as `400`); `401 Unauthorized` when the token is missing or invalid.

### Redirect to the original URL

`GET /{shortCode}`

Resolves a short code and returns an HTTP redirect.

```bash
curl -i http://localhost:8080/aB3xY9
```

Example response (`302 Found`):

```http
HTTP/1.1 302 Found
Location: https://example.com/articles/spring
```

Relevant status codes: `302 Found`; `404 Not Found` for an unknown code or an expired code found during a PostgreSQL lookup.

### Get URL statistics

`GET /api/urls/{shortCode}/stats`

**Requires authentication** (`Authorization: Bearer <token>`). Returns the persisted `Url` entity, including the current click count, but only if the requesting user owns the URL. This endpoint does not evaluate URL expiration.

```bash
curl -i http://localhost:8080/api/urls/aB3xY9/stats \
  -H 'Authorization: Bearer <token>'
```

Example response (`200 OK`):

```json
{
  "id": 1,
  "originalUrl": "https://example.com/articles/spring",
  "shortCode": "aB3xY9",
  "createdAt": "2026-08-19T12:00:00",
  "expiresAt": null,
  "clickCount": 3
}
```

Relevant status codes: `200 OK`; `401 Unauthorized` when the token is missing or invalid; `403 Forbidden` when the URL belongs to a different user; `404 Not Found` if the code is absent from PostgreSQL.

### Error response for an unknown or expired short code

The global handler produces this shape for `UrlNotFoundException`:

```json
{
  "timestamp": "2026-08-19T12:05:00",
  "status": 404,
  "error": "Not Found",
  "message": "Short URL not found"
}
```

## Database Design

The JPA entity maps to the `urls` table. With Spring Boot's default physical naming strategy, its Java properties map to snake_case column names.

| Column | Type / role | Constraints |
| --- | --- | --- |
| `id` | `Long` primary key | Generated with identity strategy |
| `original_url` | `String` | Required; maximum length 2048 |
| `short_code` | `String` | Required; maximum length 20; unique |
| `created_at` | `LocalDateTime` | Required |
| `expires_at` | `LocalDateTime` | Optional |
| `click_count` | `Long` | Required; initialized to `0` |

`Url` declares the `idx_short_code` index on `short_code` and also declares `shortCode` as unique. A `@ManyToOne` relation links each URL to its owning user through `user_id`. Schema updates are managed by the configured Hibernate setting (`spring.jpa.hibernate.ddl-auto`, defaulting to `update`; set `DDL_AUTO=validate` in production).

The `users` table is mapped by the `AppUser` entity:

| Column | Type / role | Constraints |
| --- | --- | --- |
| `id` | `Long` primary key | Generated with identity strategy |
| `name` | `String` | Required; maximum length 100 |
| `email` | `String` | Required; unique; maximum length 255 |
| `password_hash` | `String` | Required; BCrypt hash |
| `created_at` | `LocalDateTime` | Required |

`AppUser` declares the `idx_user_email` index on `email` and a unique constraint on `email`. Passwords are never stored or returned in plain text; the `urls.user_id` foreign key references `users.id`.

## Short Code Generation

`UrlService` generates a six-character code with `java.util.Random`. Each character is selected from:

```text
abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789
```

After generating a candidate, the service calls `existsByShortCode` and repeats until PostgreSQL reports that the code is unused. The entity's unique `shortCode` column provides an additional database-level uniqueness constraint.

## Redis Caching

Redis stores plain string values: the key is the short code and the value is the original URL. `RedisService` uses `RedisTemplate<String, String>` value operations to read, write, and delete these mappings; the current application flow uses reads and writes, not the delete method.

The service uses cache-aside behavior:

- A newly created URL is immediately cached.
- A redirect first reads Redis. On a hit, it returns the cached original URL after updating the click count in PostgreSQL.
- On a miss, it loads the entity from PostgreSQL, checks expiration, updates the click count, then repopulates Redis before redirecting.

URLs without an `expiresAt` receive a one-hour TTL. For URLs with an expiration, the TTL is `Duration.between(now, expiresAt)`, so Redis should evict the mapping around the URL's expiration. PostgreSQL records are not deleted when either TTL or URL expiration passes.

## URL Expiration

Expiration is optional. The request's `expiresAt` value is stored with the URL record, and a creation request with a past expiration is rejected by the service. On a cache miss, the service compares `expiresAt` with the current `LocalDateTime`; a time before now results in `UrlNotFoundException` and thus a `404` response.

For expiring URLs, Redis is written with the remaining duration. This avoids deliberately caching an expiring URL past its configured expiration, while the database-side check remains the authoritative expiration check after a cache miss.

## Analytics

Analytics consists of a single persisted counter: `clickCount`. It starts at zero when a URL is created, increases synchronously on every successful redirect, and is returned by `GET /api/urls/{shortCode}/stats`. The code does not implement event logs, aggregation jobs, asynchronous processing, or streaming analytics.

## Validation and Error Handling

`CreateUrlRequest.originalUrl` uses these Jakarta Validation constraints:

- `@NotBlank` — rejects empty or whitespace-only URLs.
- `@Pattern(regexp = "^(https?://).+")` — requires the value to start with `http://` or `https://` and contain additional characters.

`AuthRequest` requires a valid email and a password of at least 8 characters; `SignupRequest` additionally requires a `name` (max 100 characters).

The controllers apply validation with `@Valid`. `GlobalExceptionHandler`, annotated with `@RestControllerAdvice`, converts application exceptions into a structured JSON response containing a timestamp, status, error, and message:

- `UrlNotFoundException` → `404 Not Found`
- `UserAlreadyExistsException` → `409 Conflict`
- `InvalidCredentialsException` → `401 Unauthorized`
- `AccessDeniedException` → `403 Forbidden`
- `IllegalArgumentException` → `400 Bad Request`
- `MethodArgumentNotValidException` → `400 Bad Request`

## Docker

The `Dockerfile` uses `eclipse-temurin:25-jdk`, runs as a non-root `appuser`, copies a prebuilt JAR matching `target/*.jar` to `/app/app.jar`, exposes port `8080`, and starts it with `java -jar app.jar`. A `.dockerignore` keeps the build context small.

`docker-compose.yml` defines three services:

- `app`, using the locally built `url-shortener:1.0` image and exposing `8080`.
- `postgres`, using `postgres:18`, exposing host port `5433` to container port `5432`, and persisting its data in the named `postgres_data` volume.
- `redis`, using `redis:8` and exposing `6379`.

The app receives database, Redis, and JWT settings through `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, `JWT_SECRET`, and `JWT_EXPIRATION_MS`. Compose's default network lets the app reach the other services by the `postgres` and `redis` service names. Connection secrets are configured locally through Compose and are intentionally not reproduced here.

## Running Locally

### Frontend

The React + TypeScript frontend is in `frontend/`. It uses a Vite development
proxy, so start the Spring Boot API on port `8080` first, then run:

```bash
cd frontend
npm install
npm run dev
```

Open the URL Vite prints (normally `http://localhost:5173`). The app shows a
sign-up/log-in panel that stores your JWT in `localStorage`, then lets you
create links, copy or open the generated short URL, and retrieve stats for your
own links.

The Vite proxy in `frontend/vite.config.ts` is for local development only. It
forwards `/api` requests (including `/api/auth/*`) and six-character short-code
redirects to the backend at `http://localhost:8080`.

### Backend

Prerequisites: Java 25, Docker with Docker Compose, and access to Maven (the repository includes `mvnw`).

Build the application JAR without running the context-load test:

```bash
./mvnw clean package -DskipTests
```

Start only PostgreSQL and Redis, then run the Spring Boot application on the host:

```bash
docker compose up -d postgres redis
./mvnw spring-boot:run
```

The application's default configuration targets the ports exposed by those Compose services. The existing test loads the full Spring context against an in-memory H2 database (see `src/test/resources/application.properties`), so it runs without a database:

```bash
./mvnw test
```

Test the API from another terminal (authenticated):

```bash
# 1. Create an account (returns a token)
curl -i -X POST http://localhost:8080/api/auth/signup \
  -H 'Content-Type: application/json' \
  -d '{"name":"Harsh","email":"you@example.com","password":"password123"}'

# 2. Use the returned token to create a short URL
curl -i -X POST http://localhost:8080/api/urls \
  -H 'Authorization: Bearer <token>' \
  -H 'Content-Type: application/json' \
  -d '{"originalUrl":"https://example.com"}'

# 3. Redirect and stats
curl -i http://localhost:8080/<shortCode>
curl -i http://localhost:8080/api/urls/<shortCode>/stats \
  -H 'Authorization: Bearer <token>'
```

Replace `<token>` with the JWT from the sign-up response and `<shortCode>` with the `shortCode` returned by the create request. Stop the supporting containers when finished:

```bash
docker compose down
```

## Running with Docker Compose

The Compose file references a local application image rather than building it, and the Dockerfile requires a JAR in `target/`. Build both before starting the stack:

```bash
./mvnw clean package -DskipTests
docker build -t url-shortener:1.0 .
docker compose up
```

Use `docker compose up -d` to run it in the background and `docker compose down` to stop the containers. The named PostgreSQL volume is retained by `down`; do not add `-v` unless deleting local database data is intended.

## Deployment (free tier, Azure first)

This project can be deployed entirely within free-tier cloud services. A reverse
proxy (Caddy or Nginx) serves the built frontend and routes `/api/*` and the
six-character `/{shortCode}` paths to the Spring Boot backend under one domain,
keeping requests same-origin so the frontend can use relative `/api/...` calls
and generated short links point at the same host:

```text
https://shortie.example.com
            |
       Caddy or Nginx
       /      |      \
 frontend  /api/*  /{shortCode}
             \      /
        Spring Boot
             |      |
       PostgreSQL  Redis
```

### Option 1: Azure (recommended)

For a small personal or portfolio deployment on the **Azure free tier**, use an
Azure Container Apps environment (or a single B1s/B2s Linux VM) running the
Stack, with Azure Database for PostgreSQL Flexible Server (free tier) and Azure
Cache for Redis (free tier). Steps:

1. Create an Azure account, enable MFA, and set up a budget alert. Confirm the
   current free-tier limits for Azure Container Apps, Azure Database for
   PostgreSQL Flexible Server, and Azure Cache for Redis before starting.
2. Push the built Docker image to Azure Container Registry (ACR) or Docker Hub.
3. Provision a **PostgreSQL Flexible Server** on the free tier and a **Redis
   Cache** on the free tier. Record the connection details.
4. Create a **Container App** (or a Linux VM with Docker Compose) and set the
   environment variables: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`,
   `REDIS_PORT`, and a strong unique `JWT_SECRET`.
5. Set `DDL_AUTO=validate` (or use Flyway/Liquibase migrations) and keep
   `SHOW_SQL=false` for production.
6. Expose the app over HTTPS at a custom domain. Use one domain for both the
   frontend and the `/api` + redirect routes (served by Caddy/Nginx or Azure's
   ingress).
7. Back up PostgreSQL with automated/manual `pg_dump` snapshots.

> Note: Azure free tiers are region-dependent and can change. Verify current
> limits and prices before relying on them; the same deployment pattern works on
> any single small Linux VM.

### Option 2: AWS

For a small personal or portfolio deployment, the simplest AWS architecture is
one EC2 instance (free tier eligible) running the frontend, Spring Boot backend,
PostgreSQL, and Redis with Docker Compose, with Caddy or Nginx in front:

1. Create an AWS account, enable MFA, and create a billing budget alert.
2. Launch a small Ubuntu EC2 instance with a 20-30 GB EBS volume. Allow inbound
   HTTP (`80`) and HTTPS (`443`); restrict SSH (`22`) to your own IP address.
3. Allocate and associate an Elastic IP, then create a DNS record for your
   domain (for example, `shortie.example.com`) that points to it.
4. Install Docker Engine and the Docker Compose plugin, then clone this
   repository on the instance.
5. Build the frontend into `frontend/dist`, build the backend JAR, and create a
   production Compose configuration that keeps PostgreSQL and Redis private to
   the Docker network. Only the reverse proxy should publish ports `80` and
   `443`.
6. Put database and Redis credentials in a server-only `.env` file. Do not
   commit that file. Set the Spring environment variables `DB_URL`,
   `DB_USERNAME`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PORT`, and `JWT_SECRET`.
7. Start the production stack:

   ```bash
   docker compose -f docker-compose.prod.yml up -d --build
   ```

8. Verify sign-up/login, `POST /api/urls`, a short-code redirect, and the
   statistics endpoint through the public HTTPS domain. Back up PostgreSQL
   regularly with `pg_dump` to S3 and take EBS snapshots before major changes.

Caddy can obtain and renew TLS certificates automatically. Its production
routing should send `/api/*` and a six-character root path to Spring Boot, and
serve the frontend's `index.html` for all other paths.

For a fully managed, higher-scale AWS architecture, use Amplify Hosting (or S3
+ CloudFront) for the frontend, ECS Fargate for the backend, RDS PostgreSQL,
and ElastiCache Redis.

## Project Structure

```text
.
├── Dockerfile
├── docker-compose.yml
├── frontend
│   └── src
│       ├── App.tsx
│       └── styles.css
├── pom.xml
├── src
│   ├── main
│   │   ├── java/url_shortener
│   │   │   ├── UrlShortenerApplication.java
│   │   │   ├── config/SecurityConfig.java
│   │   │   ├── controller/
│   │   │   │   ├── AuthController.java
│   │   │   │   ├── RedirectController.java
│   │   │   │   └── UrlController.java
│   │   │   ├── dto/
│   │   │   │   ├── AuthRequest.java
│   │   │   │   ├── AuthResponse.java
│   │   │   │   ├── CreateUrlRequest.java
│   │   │   │   └── SignupRequest.java
│   │   │   ├── entity/
│   │   │   │   ├── AppUser.java
│   │   │   │   └── Url.java
│   │   │   ├── exception/
│   │   │   │   ├── GlobalExceptionHandler.java
│   │   │   │   ├── InvalidCredentialsException.java
│   │   │   │   ├── UrlNotFoundException.java
│   │   │   │   └── UserAlreadyExistsException.java
│   │   │   ├── repository/
│   │   │   │   ├── UrlRepository.java
│   │   │   │   └── UserRepository.java
│   │   │   ├── security/
│   │   │   │   ├── JwtAuthenticationFilter.java
│   │   │   │   └── JwtService.java
│   │   │   └── service/
│   │   │       ├── AuthService.java
│   │   │       ├── RedisService.java
│   │   │       ├── UrlService.java
│   │   │       └── UserService.java
│   │   └── resources/application.properties
│   └── test/java/url_shortener/UrlShortenerApplicationTests.java
└── mvnw
```

## Design Decisions

- **Layered application:** HTTP concerns, application logic, security, Redis, and database access are kept in separate controller, service, security, and repository classes.
- **JWT authentication:** Passwords are BCrypt-hashed, and a signed JWT issued at sign-up/login authorizes the protected create and stats endpoints. Each URL is scoped to its owner.
- **PostgreSQL persistence:** URL metadata, click counts, and user records survive Redis TTL expiry and application restarts.
- **Redis cache-aside access:** Redis reduces original-URL lookups on cache hits, while PostgreSQL supplies data and rebuilds the cache on misses.
- **Uniqueness safeguards:** Candidate codes are checked through the repository before use and constrained as unique in the entity mapping.
- **Containerized local stack:** Compose provides compatible PostgreSQL and Redis services and supplies service-host connection settings to the app container; the image runs as a non-root user.

## Limitations / Future Improvements

The following are not implemented in the current codebase, but are good next steps:

- Rate limiting or abuse prevention.
- Custom aliases and URL management (update or delete) endpoints.
- Email verification, password reset, and refresh-token rotation (JWTs currently have a fixed 24-hour expiry with no revocation).
- Asynchronous, event-based, or Kafka-backed analytics.
- Database migrations such as Flyway or Liquibase (production should move from `ddl-auto=update` to versioned migrations with `validate`).
- Metrics, tracing, centralized logging, and health-focused operational tooling (e.g. Spring Boot Actuator).
- Redis high availability, load balancing, or horizontal application scaling.
- A full endpoint-level test suite; the existing test only verifies that the Spring application context loads.

> **Security note:** the baked-in `JWT_SECRET` default in `application.properties` is for local development only. Always override it with a strong, unique value via the `JWT_SECRET` environment variable in any shared or public deployment.

## Author

Harsh
