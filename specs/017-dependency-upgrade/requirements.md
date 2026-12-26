# Dependency Upgrade Requirements

## Introduction

Bring the backend, frontend and build images back onto supported, patched versions before new feature work starts. Versions and findings below were checked on 2026-12-26, and the main jumps were tried in throwaway copies of the repo (see `design.md`).

## Why now

| Component | Today | Status | Target |
|---|---|---|---|
| Spring Boot | 3.3.5 | EOL 2025-06-30 | 4.2.1 (supported to 2027-12-31) |
| Spring AI | 1.1.0 | Built for Boot 3.5, running on 3.3 | 2.1.1 (built for Boot 4.2) |
| Spring Cloud AWS | 3.2.0, wrong BOM | Downgrades Spring libraries | 4.2.2, correct BOM |
| Node (Docker build) | 20 | EOL 2026-04-30 | 26 (LTS, EOL 2029-04-30) |
| React | 18.3 | No longer actively supported | 19.3 |
| Vite | 5.4 | Critical advisory, no fix in 5.x | 8.4 |
| npm audit | 25 findings (2 critical, 16 high) | | 2 moderate, build-time only |
| Java | 21 | LTS to 2031 | Keep |
| PostgreSQL | 16 | Supported to 2028-11 | Keep |

Boot 3.5 (EOL 2026-06-30) and 4.0 (EOL 2026-12-31) are not valid destinations. 3.5 is only a stepping stone.

## Requirements

### REQ-1: Trustworthy baseline
- Unit and integration tests pass locally on current Docker versions
- CI runs backend tests and frontend lint, typecheck and build on every pull request
- Frontend lint and typecheck pass with zero errors

### REQ-2: Supported versions
- Every framework in the table above is at its target
- Library versions managed by Spring Boot are not pinned or overridden in `pom.xml`
- Dependencies that no code uses are removed

### REQ-3: No regressions for self-hosted users
- Existing `.env` files keep working after pulling the new image, for all four documented LLM providers
- Application logs are still emitted, in both JSON and plain format
- Flyway migrations still run on startup, and no committed migration is modified
- REST responses keep the same JSON shape, including date formats

### REQ-4: No known high or critical vulnerabilities
- `npm audit` reports no high or critical findings in `frontend/`
- The JWT signing key is never a value committed to the repository

### REQ-5: Stay current
- Automated dependency update pull requests are enabled for Maven, npm, Docker and GitHub Actions

## Out of scope

Deferred because none is needed for support or security, and each is a migration of its own: Tailwind 4, TypeScript 7, ESLint 10, Java 25, PostgreSQL 18+, native Jackson 3, `RestTemplate` to `RestClient`, and upgrades to `video/`.
