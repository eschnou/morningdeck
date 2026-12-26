# Dependency Upgrade Design

## Approach

Fix the baseline first, then upgrade in small, separately mergeable steps. Backend and frontend tracks are independent after Phase 1.

## What was tested

All runs used scratch copies; no project code was changed.

| Trial | Unit (196) | Integration (157) |
|---|---|---|
| Today, unmodified | pass | Suite cannot start: no usable Docker environment |
| Correct AWS BOM + Testcontainers 1.21.4 | pass | pass |
| Boot 3.5.16, Spring AI 1.1.8, AWS 3.4.2 | pass, no code changes | 155 pass, 2 fail |
| Boot 4.2.1, Spring AI 2.1.1, AWS 4.2.2 | pass, after small code changes | 155 pass, same 2 fail |

The two failures have known causes:
- `BriefingCoreIT.shouldHardDeleteDayBrief`: the test shares one persistence context, so the brief's `sources` list is stale. Passes with `entityManager.flush()` and `clear()` before the delete call.
- `EmailServiceIT`: caused by GreenMail 2.1.18 (TLS certificate not trusted). Passes with GreenMail 2.0.1.

jjwt 0.13.0 and meilisearch-java 0.22.2 were tried on Boot 4.2: `AuthenticationIT` and the Meilisearch ITs pass, against the existing Meilisearch v1.12 server.

Frontend: router 7, zod 4, Vite 8 and React 19 each build, alone and together. This proves they compile, not that they behave: there are no frontend tests.

Not tested: real AWS (SES, SQS, S3), a real LLM provider, Docker image builds, and the UI in a browser.

## Findings that shape the plan

### 1. The wrong BOM downgrades Spring
`pom.xml` imports `io.awspring.cloud:spring-cloud-aws`, the project's own build parent. The published BOM is `spring-cloud-aws-dependencies`. The effect today:

| Library | Boot 3.3.5 ships | Actually resolved |
|---|---|---|
| Spring Framework | 6.1.14 | 6.1.10 |
| Spring Security | 6.3.4 | 6.2.5 |
| Spring Data JPA | 3.3.5 | 3.2.7 |
| Jackson | 2.17.2 | 2.15.4 |

It also overrides the Testcontainers and AWS SDK BOMs declared after it, so bumping those versions has no effect until this is fixed.

### 2. Boot 4.2 silently disables all logging
`logback-spring.xml` uses `<if condition=...>`. With the Logback version in Boot 4.2 neither branch is applied, both appenders are dropped, and the app logs nothing. **Tests still pass.**

Decision: delete `logback-spring.xml` and use Boot's built-in structured logging (`logging.structured.format.console`). This also removes `logback-contrib` and `janino`. JSON field names will change, so check anything that parses the logs.

### 3. Spring AI 2 no longer adds `/v1`
Measured against a local stub server:

| `OPENAI_BASE_URL` | Spring AI 1.1 calls | Spring AI 2.1 calls |
|---|---|---|
| `http://host` | `/v1/chat/completions` | `/chat/completions` |
| `http://host/v1` | `/v1/v1/chat/completions` | `/v1/chat/completions` |

So the documented OpenRouter and Ollama URLs produce a doubled `/v1` today, while the OpenAI default and Groq URLs would break after the upgrade.

Decision: normalise the setting at startup by appending `/v1` when the URL does not already end with it. That is correct for all four documented providers and needs no `.env` changes. Cover it with a unit test.

### 4. The JWT signing key is public
Not a dependency issue, but it should not wait. `application.properties` hardcodes `spring.security.jwt.secret`, and the documented `JWT_SECRET` variable is not read anywhere. Any instance that does not override the Spring property directly signs tokens with a key that is in the repository, so a token can be forged for any known username.

Decision: read `${JWT_SECRET}` with no default, pass it through both self-host compose files, and fail startup with a clear message when it is missing. Existing sessions are invalidated once.

### 5. Flyway needs its own starter
In Boot 4, Flyway auto-configuration moved to `spring-boot-starter-flyway`. With only `flyway-core` on the classpath, migrations do not run.

### 6. Found during implementation: silent behaviour changes
Tests did not catch these. They came from running the old and new applications side by side:

- **Spring AI request options replace the client defaults** instead of merging with them. The lite/heavy model choice and the temperature were dropped. Requests now carry complete options, covered by `SpringAiServiceTest`
- **Spring AI no longer sends `temperature: 0.7`** by default. Now set through `application.ai.temperature`
- **LLM calls now time out** after 60 seconds by default, and `spring.ai.retry.*` no longer applies. Set to 2 minutes with 3 retries, adjustable with `OPENAI_TIMEOUT`
- **`server.error.*` was renamed** to `spring.web.error.*`. The old keys are ignored, so error responses lost their `message`
- **The JAR grows from 121 MB to 222 MB**, mostly the OpenAI Java SDK (75 MB) that Spring AI 2 depends on

## Boot 4.2 code changes

| Where | Change |
|---|---|
| 3 health indicators | Import from `org.springframework.boot.health.contributor` |
| `ErrorConfiguration` | Import from `org.springframework.boot.web.error` |
| `SecurityConfig` | Pass `UserDetailsService` to the `DaoAuthenticationProvider` constructor |
| `AiClientConfig`, `SpringAiService` | Pass options builders; `ResponseFormat` moved to `OpenAiChatModel` |
| `RedditFetcher` | `fromHttpUrl` becomes `fromUriString` |
| `JwtService` | `parserBuilder()` becomes `parser()` (jjwt 0.13) |
| 11 MockMvc ITs | New `AutoConfigureMockMvc` package, via `spring-boot-starter-webmvc-test` |
| `pom.xml` | Testcontainers 2 artifact names |

### Jackson
Boot 4 defaults to Jackson 3. The code uses the Jackson 2 `ObjectMapper` in 5 main and 12 test files, and `jackson-module-jsonSchema` for LLM schemas.

Decision: stay on Jackson 2 for this upgrade with `spring-boot-jackson2`, `spring.jackson2.*` properties and `spring.http.converters.preferred-json-mapper=jackson2`. This is the tested configuration. It is a bridge, so native Jackson 3 should be the first follow-up.

## Dead weight to remove

- **Maven, no imports in the code:** `commons-io`, `commons-text`, `org.json`, `jakarta.xml.bind-api`, `jaxb-impl`
- **Maven repositories:** `spring-milestones` and the `OpenGPA` GitHub repository, which returns 401 on lookups
- **npm:** `@hookform/resolvers`. `@tanstack/react-query` is only mounted as a provider, with no queries
- **21 unused shadcn/ui components** and the packages only they use (`recharts`, `vaul`, `cmdk`, `embla-carousel-react`, `react-day-picker`, `react-resizable-panels`, `input-otp`, `react-hook-form` and several Radix packages). Any of them can be re-added with the shadcn CLI
- **Files:** `frontend/bun.lockb` (npm is the package manager in use) and the root `Dockerfile` (Playwright image that nothing references)

Removing the unused components first shrinks the React 19 step: `vaul` 0.9 does not accept React 19 and would simply be gone.

## Rollback

Each phase is its own pull request. No phase changes the database schema, so reverting means redeploying the previous image. Publish the final images under a new version, and only move `latest` after the smoke test, since the quick-start compose file tracks `latest`.
