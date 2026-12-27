# Dependency Upgrade - Implementation Tasks

Each phase is one pull request unless noted. Phases 2-3 (backend) and 4-5 (frontend) can run in parallel after Phase 1.

## Phase 0: JWT secret (ship on its own, first)

- [x] Read `spring.security.jwt.secret` from `${JWT_SECRET}`, with no default
- [x] Fail startup with a clear message when it is missing
- [x] Add `JWT_SECRET` to both self-host compose files and `.env.selfhost.example`, with a generation command
- [x] Upgrade note in `deployment.md`: new required variable, users must log in again

## Phase 1: Trustworthy baseline

- [x] Replace the `spring-cloud-aws` BOM with `spring-cloud-aws-dependencies`
- [x] Bump Testcontainers to 1.21.4
- [x] Remove unused Maven dependencies and both extra repositories
- [x] Remove unused npm packages, unused UI components, `bun.lockb` and the root `Dockerfile`
- [x] Fix adding a source from `/sources`: `AddSourceDialog` sends no `briefingId` there and the backend rejects it. Let the user pick a brief. This is also the one type error
- [x] Fix the 4 lint errors
- [x] Add a `typecheck` script to `frontend/package.json`
- [x] Add a CI workflow: `mvn verify`, plus frontend lint, typecheck and build
- [x] **Gate:** all backend tests pass locally
- [ ] **Gate:** CI is green (needs the branches to be pushed)

## Phase 2: Spring Boot 3.5 (stepping stone, do not release)

- [x] Boot 3.5.16, Spring AI 1.1.8, Spring Cloud AWS 3.4.2, springdoc 2.8.17
- [x] Drop version pins that Boot manages (`httpclient5`, `awaitility`, `jakarta.mail`, AWS SDK and Testcontainers BOMs)
- [x] Bump `jsoup`, `rome`, `wiremock`
- [x] Fix `shouldHardDeleteDayBrief`; keep GreenMail at 2.0.1
- [x] Replace `logback-spring.xml` with built-in structured logging
- [x] Review deprecation warnings: they become errors in Phase 3
- [x] **Gate:** all tests pass and logs appear in both formats

## Phase 3: Spring Boot 4.2

- [x] Boot 4.2.1, Spring AI 2.1.1, Spring Cloud AWS 4.2.2, springdoc 3.3.1, Testcontainers 2
- [x] Add the Flyway, Jackson 2 and webmvc-test starters
- [x] Apply the code changes listed in `design.md`
- [x] Normalise `OPENAI_BASE_URL`, with a unit test for all four documented providers
- [x] jjwt 0.13.0 and meilisearch-java 0.22.2
- [x] Compare JSON responses with the previous version, especially dates and nulls
- [x] **Gate:** all tests pass
- [x] **Gate:** start from an empty database and from a copy of an existing one
- [x] **Gate:** enrichment and report generation checked against a stub LLM server
- [ ] **Gate:** one enrichment call against the real LLM provider
- [ ] **Gate:** SES, SQS and S3 checked in AWS (done locally with the systemd configuration, an instance role and emulated services: verification email sent, newsletter received and imported)

## Phase 4: Frontend security updates

- [x] In-range updates (`npm update`)
- [x] Vite 8 with `@vitejs/plugin-react-swc` 4
- [x] React Router 7
- [x] Zod 4: replace `error.errors` with `error.issues` in 7 files
- [ ] Remove `lovable-tagger` if Lovable is no longer used (kept: owner's call, it works with Vite 8)
- [x] Add a small Playwright smoke test: login, create brief, add source, read item, settings
- [x] **Gate:** no high or critical `npm audit` findings, and the smoke test passes

## Phase 5: React 19

- [x] React 19 with matching type packages
- [x] `next-themes` and `sonner`: removed in Phase 1, the Sonner toaster was never used
- [x] Remaining small majors: `date-fns` 4, `lucide-react` 1, `tailwind-merge` stays on 2.x until Tailwind 4
- [x] ESLint 10 (9 is out of support), without the new React Compiler rules
- [x] `framer-motion` 15, with a visual check of the landing page
- [x] **Gate:** smoke test passes, and screenshots of 14 screens match the previous version

## Phase 6: Images, automation and docs

- [x] Node 26 in `frontend/Dockerfile`; pin the nginx version
- [x] Update GitHub Actions versions
- [x] Enable Dependabot or Renovate for Maven, npm, Docker and Actions, with minor updates grouped
- [x] Build both images and test the self-host compose file with an existing `.env` (plus `JWT_SECRET`): register, create a brief, add a feed, read a scored item and a report in the browser, with a stubbed LLM
- [x] Fix the frontend healthcheck, which tried IPv6 and always reported unhealthy
- [x] Update version mentions in `README.md`, `documentation/` and the `CLAUDE.md` files, and correct the claim that tests use H2 (they use Testcontainers)
- [ ] Publish a new version, then move `latest`

## Follow-ups (separate specs)

- [ ] Rename `SERVER_FORWARDHEADERSSTRATEGY`: still works, but deprecated since Spring Boot 4.2
- [ ] Native Jackson 3, replacing `jackson-module-jsonSchema`
- [ ] `RestTemplate` to `RestClient`
- [ ] Tailwind 4 and TypeScript 7
- [ ] Enable the React Compiler lint rules (18 findings today)
