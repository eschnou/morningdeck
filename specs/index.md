# Specs Index

## Steering Documents
- [product.md](./product.md) - Business-level overview of the application

## Feature Specs

| # | Slug | Description | Status |
|---|------|-------------|--------|
| 001 | [core-engine](./001-core-engine/) | Backend processing pipeline (ingestion, scoring, summarization) | |
| 002 | [core-ui](./002-core-ui/) | Frontend SPA (React + TypeScript) | |
| 003 | [briefing-core](./003-briefing-core/) | Briefing as top-level entity, relevance scoring refactor | |
| 004 | [feed-queue](./004-feed-queue/) | Feed fetching queue and immediate polling on creation | |
| 005 | [email-source](./005-email-source/) | Newsletter/email ingestion source | |
| 006 | [web-source](./006-web-source/) | Web page scraping with LLM extraction | |
| 007 | [fetch-web](./007-fetch-web/) | Full article content fetching for enrichment | |
| 008 | [source-items](./008-source-items/) | Source item list and detail panel | |
| 009 | [mark-read](./009-mark-read/) | Read/unread tracking and save for later | |
| 010 | [brief-ordering](./010-brief-ordering/) | Drag-and-drop brief reordering | |
| 011 | [meilisearch-search](./011-meilisearch-search/) | Instant search-as-you-type with Meilisearch | |
| 012 | [credit-per-item](./012-credit-per-item/) | Per-item credit consumption for AI processing | |
| 013 | [usage-track](./013-usage-track/) | AI API call tracking and cost analysis | |
| 014 | [email-verification](./014-email-verification/) | Email verification for new registrations | |
| 015 | [private-beta](./015-private-beta/) | Invite-code gated registration | |
| 016 | [admin-dashboard](./016-admin-dashboard/) | Admin panel for user and system management | |
| 017 | [dependency-upgrade](./017-dependency-upgrade/) | Upgrade to Spring Boot 4.2, React 19 and supported libraries | In Progress |
| 018 | [mcp-server](./018-mcp-server/) | Read-only MCP server with OAuth for remote AI agents | In Progress |
