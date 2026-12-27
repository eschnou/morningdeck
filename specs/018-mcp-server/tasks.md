# MCP Server: Tasks

## Phase 1: Authorization server

- [x] Migration, properties and filter chains
- [x] Registration (DCR and CIMD), with SSRF protection and limits
- [x] Sign-in and consent pages
- [x] Hashed token storage, refresh tokens for public clients
- [x] Integration tests of the full flow and of its abuse cases

## Phase 2: MCP server

- [x] MCP endpoint, access token check, protected resource metadata
- [x] Tools and combined news search
- [x] Integration tests, including isolation between users

## Phase 3: Management

- [x] REST API and "Connected apps" section in Settings
- [x] Cleanup job
- [x] Self-host configuration (nginx, compose, environment)

## Phase 4: Verification and documentation

- [x] Test with a real MCP client
- [x] Test the Docker images
- [x] Documentation
- [ ] Connect Claude to production (needs a deployment)
